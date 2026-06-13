package com.waternet.backend.zeromq.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.waternet.backend.entity.RepairOrder;
import com.waternet.backend.mapper.RepairOrderMapper;
import com.waternet.backend.zeromq.config.ZeroMqProperties;
import com.waternet.backend.zeromq.dto.message.AiAlarmMessage;
import com.waternet.backend.zeromq.enums.LeakLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * AI 预警驱动的抢修工单创建服务。
 *
 * <p>Java 业务层写入 {@code repair_order} 表，符合跨语言权限：
 * 时序表由 C++ 写入，工单由 Java 写入。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RepairOrderCreateService {

    /** 工单状态：待处理 */
    private static final short ORDER_STATUS_PENDING = 0;

    private final RepairOrderMapper repairOrderMapper;
    private final ZeroMqProperties properties;

    /**
     * 根据 Python 预警消息创建抢修工单。
     *
     * @return {@code true} 成功新建；{@code false} 因重复抑制跳过
     */
    @Transactional
    public boolean createFromAiAlarm(AiAlarmMessage message) {
        if (isDuplicateAlarm(message.getDeviceId())) {
            log.info("该设备短时间重复预警，跳过工单创建: deviceId={}", message.getDeviceId());
            return false;
        }

        RepairOrder order = new RepairOrder();
        order.setOrderId(UUID.randomUUID());
        order.setDeviceId(message.getDeviceId().trim());
        order.setLeakLevel(message.getLeakLevel());
        order.setLeakLocation(StringUtils.hasText(message.getLeakLocation())
                ? message.getLeakLocation().trim()
                : buildDefaultLocation(message));
        order.setOrderStatus(ORDER_STATUS_PENDING);
        order.setAssignUserId(null);
        order.setCreateTime(message.getAlarmTime() != null ? message.getAlarmTime() : LocalDateTime.now());
        order.setFinishTime(null);
        order.setIsDelete(false);

        try {
            repairOrderMapper.insert(order);
            log.info("AI 预警工单已创建: orderId={}, deviceId={}, leakLevel={}",
                    order.getOrderId(), order.getDeviceId(), order.getLeakLevel());
            return true;
        } catch (Exception ex) {
            log.error("预警工单数据库写入失败: deviceId={}", message.getDeviceId(), ex);
            return false;
        }
    }

    /**
     * 同一设备在配置窗口内已有待处理/处理中工单则视为重复预警。
     */
    private boolean isDuplicateAlarm(String deviceId) {
        LocalDateTime since = LocalDateTime.now()
                .minusMinutes(properties.getAlarm().getDuplicateWindowMinutes());

        Long count = repairOrderMapper.selectCount(new LambdaQueryWrapper<RepairOrder>()
                .eq(RepairOrder::getDeviceId, deviceId.trim())
                .in(RepairOrder::getOrderStatus, ORDER_STATUS_PENDING, (short) 1)
                .ge(RepairOrder::getCreateTime, since));
        return count != null && count > 0;
    }

    private String buildDefaultLocation(AiAlarmMessage message) {
        String levelLabel = LeakLevel.isValid(message.getLeakLevel())
                ? "等级" + message.getLeakLevel()
                : "未知等级";
        return "DMA分区" + message.getZoneId() + " " + levelLabel + "漏损预警";
    }
}
