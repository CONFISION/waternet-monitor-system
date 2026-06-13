package com.waternet.backend.zeromq.listener;

import com.waternet.backend.zeromq.config.ZeroMqProperties;
import com.waternet.backend.zeromq.handler.ZmqMessageHandler;
import com.waternet.backend.zeromq.service.ZeroMqStatusService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.zeromq.SocketType;
import org.zeromq.ZContext;
import org.zeromq.ZMQ;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ZeroMQ 订阅客户端：套接字创建、独立监听线程、消息分发、断连重连与线程自愈。
 *
 * <p>运行在后台守护线程，不阻塞 SpringBoot Web 主线程。
 * 项目关闭时通过 {@link PreDestroy} 优雅释放 ZMQ 资源。</p>
 */
@Slf4j
@Component
public class ZeroMqSubscriber {

    private final ZeroMqProperties properties;
    private final ZeroMqStatusService statusService;
    private final Map<String, ZmqMessageHandler> handlerByTopic;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean shutdown = new AtomicBoolean(false);

    private Thread listenerThread;
    private ZContext context;
    private ZMQ.Socket socket;

    public ZeroMqSubscriber(ZeroMqProperties properties,
                            ZeroMqStatusService statusService,
                            List<ZmqMessageHandler> handlers) {
        this.properties = properties;
        this.statusService = statusService;
        this.handlerByTopic = new HashMap<>();
        for (ZmqMessageHandler handler : handlers) {
            this.handlerByTopic.put(handler.topic(), handler);
        }
    }

    /**
     * 应用就绪后启动监听（确保 Spring 容器与数据库连接已初始化）。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!properties.isEnabled()) {
            log.info("ZeroMQ 订阅客户端已禁用 (waternet.zmq.enabled=false)");
            return;
        }
        startListenerThread();
    }

    @PreDestroy
    public void shutdown() {
        shutdown.set(true);
        running.set(false);
        closeSocketQuietly();
        if (listenerThread != null) {
            listenerThread.interrupt();
            try {
                listenerThread.join(3_000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        if (context != null) {
            context.close();
            context = null;
        }
        statusService.markDisconnected("服务已关闭");
        statusService.markListenerAlive(false);
        log.info("ZeroMQ 订阅客户端已优雅关闭，资源已释放");
    }

    private void startListenerThread() {
        if (running.get()) {
            return;
        }
        listenerThread = new Thread(this::listenLoop, "zeromq-subscriber");
        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    /**
     * 监听主循环：连接 → 接收 → 分发；异常时重连，线程退出时自动重启。
     */
    private void listenLoop() {
        while (!shutdown.get()) {
            running.set(true);
            statusService.markListenerAlive(true);
            try {
                connectAndSubscribe();
                receiveMessages();
            } catch (Exception ex) {
                log.error("ZeroMQ 监听线程异常: {}", ex.getMessage(), ex);
                statusService.markDisconnected(ex.getMessage());
            } finally {
                closeSocketQuietly();
                statusService.markDisconnected("连接已关闭");
            }

            if (shutdown.get()) {
                break;
            }

            log.warn("消息监听线程异常退出或连接断开，{}ms 后尝试重启",
                    properties.getThreadRestartDelayMs());
            statusService.markListenerAlive(false);
            sleep(properties.getThreadRestartDelayMs());
            log.info("尝试重启 ZeroMQ 监听线程...");
        }
        running.set(false);
        statusService.markListenerAlive(false);
    }

    private void connectAndSubscribe() {
        closeSocketQuietly();

        context = new ZContext();
        socket = context.createSocket(SocketType.SUB);
        socket.setReceiveTimeOut((int) properties.getRecvTimeoutMs());
        socket.setLinger(0);

        String address = properties.resolvedConnectAddress();
        log.info("ZeroMQ 订阅端连接中: {}", address);
        socket.connect(address);

        for (String topic : handlerByTopic.keySet()) {
            socket.subscribe(topic.getBytes(StandardCharsets.UTF_8));
            log.info("ZeroMQ 已订阅主题: {}", topic);
        }

        statusService.markConnected();
        log.info("ZeroMQ 订阅端连接成功，开始监听消息");
    }

    private void receiveMessages() {
        while (!shutdown.get() && running.get()) {
            try {
                byte[] topicFrame = socket.recv(0);
                if (topicFrame == null) {
                    continue;
                }

                byte[] bodyFrame = socket.recv(0);
                if (bodyFrame == null || bodyFrame.length == 0) {
                    log.warn("接收空消息体，已丢弃");
                    continue;
                }

                String topic = new String(topicFrame, StandardCharsets.UTF_8);
                String body = new String(bodyFrame, StandardCharsets.UTF_8);

                statusService.recordMessage(topic);
                dispatch(topic, body);

            } catch (org.zeromq.ZMQException ex) {
                if (shutdown.get()) {
                    break;
                }
                log.error("ZeroMQ 套接字接收异常，启动重连: {}", ex.getMessage());
                statusService.markDisconnected("套接字接收异常: " + ex.getMessage());
                sleep(properties.getReconnectIntervalMs());
                connectAndSubscribe();
            }
        }
    }

    private void dispatch(String topic, String jsonBody) {
        ZmqMessageHandler handler = handlerByTopic.get(topic);
        if (handler == null) {
            log.warn("收到未注册主题消息，已忽略: topic={}", topic);
            return;
        }
        try {
            log.debug("收到消息: topic={}, bodyLength={}", topic, jsonBody.length());
            handler.handle(jsonBody);
        } catch (Exception ex) {
            log.error("消息业务处理异常: topic={}", topic, ex);
        }
    }

    private void closeSocketQuietly() {
        if (socket != null) {
            try {
                socket.close();
            } catch (Exception ignored) {
                // 关闭阶段忽略
            }
            socket = null;
        }
        if (context != null) {
            try {
                context.close();
            } catch (Exception ignored) {
                // 关闭阶段忽略
            }
            context = null;
        }
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
