/**
 * @file    main.cpp
 * @brief   WaterNet C++ 实时计算引擎 —— 主入口
 *
 * 程序架构（单线程事件循环）：
 *
 *   ┌──────────────────────────────────────────────────────────┐
 *   │  启动 → 加载配置 → 绑定 ZMQ PUB Socket                  │
 *   │                                                          │
 *   │  ┌─────────────── 主计算循环（每 AGG_INTERVAL_SEC 一次）─┤
 *   │  │                                                       │
 *   │  │  1. 从 PostgreSQL 拉取噪声数据 + 设备元信息           │
 *   │  │  2. 声波降噪（中值 + Butterworth + 特征提取）         │
 *   │  │  3. 加载管网拓扑（DB → Fallback 演示管网）            │
 *   │  │  4. Hardy-Cross 水力平差                              │
 *   │  │  5. EPANET 精化仿真（可选，支持 Fallback）            │
 *   │  │  6. 构造 FLOW_AGG 消息 + 异常检测                     │
 *   │  │  7. ZeroMQ PUB 推送至 Java 后端                       │
 *   │  │                                                       │
 *   │  └────────────────────────────────────────────────────── ┘
 *   └──────────────────────────────────────────────────────────┘
 *
 * 信号处理：SIGINT / SIGTERM → 优雅退出（关闭 ZMQ Socket，释放资源）
 *
 * 配置文件：config/engine.env（KEY=VALUE 格式，支持 # 注释）
 *
 * @author  WaterNet C++ Engine
 * @version 1.0
 */
#include "noise_denoiser.h"
#include "hydraulic_solver.h"
#include "epanet_runner.h"
#include "zmq_publisher.h"
#include "pg_reader.h"

#include <atomic>
#include <chrono>
#include <csignal>
#include <filesystem>
#include <format>
#include <fstream>
#include "wn_print.h"
#include <sstream>
#include <string>
#include <thread>
#include <unordered_map>

// ============================================================
// 全局停止标志（信号处理）
// ============================================================

namespace {

std::atomic<bool> g_stop{false};

void signal_handler(int sig) {
    println("\n[Main] 收到信号 {}，准备退出...", sig);
    g_stop.store(true, std::memory_order_release);
}

// ============================================================
// 配置加载（engine.env）
// ============================================================

/**
 * @brief  从 KEY=VALUE 格式文件加载配置
 * @param  path  配置文件路径
 * @return 配置 Map；文件不存在时返回空 Map（使用默认值）
 */
std::unordered_map<std::string, std::string> load_config(
    const std::filesystem::path& path)
{
    std::unordered_map<std::string, std::string> cfg;

    if (!std::filesystem::exists(path)) {
        println("[Main] WARN 配置文件不存在: {}，使用内置默认值",
                     path.string());
        return cfg;
    }

    std::ifstream f(path);
    std::string line;
    while (std::getline(f, line)) {
        // 跳过注释和空行
        if (line.empty() || line[0] == '#') continue;
        const auto eq = line.find('=');
        if (eq == std::string::npos) continue;
        const std::string key = line.substr(0, eq);
        const std::string val = line.substr(eq + 1);
        cfg[key] = val;
    }
    println("[Main] INFO 已加载配置 {} 项: {}", cfg.size(), path.string());
    return cfg;
}

/**
 * @brief  从配置 Map 中取值，不存在则返回默认值
 */
std::string cfg_get(const std::unordered_map<std::string, std::string>& cfg,
                    const std::string& key,
                    const std::string& default_val)
{
    const auto it = cfg.find(key);
    return (it != cfg.end()) ? it->second : default_val;
}

} // anonymous namespace

// ============================================================
// 主程序入口
// ============================================================

int main() {
    println("================================================================");
    println(" WaterNet C++ 实时计算引擎 v1.0");
    println(" 功能：声波降噪 / 水力平差 / EPANET 仿真 / ZeroMQ 推送");
    println("================================================================");

    // 注册信号处理（SIGINT = Ctrl+C，SIGTERM = 系统停止）
    std::signal(SIGINT,  signal_handler);
    std::signal(SIGTERM, signal_handler);

    // --- 加载配置 ---
    const auto cfg = load_config("config/engine.env");

    const std::string pg_conn_str  = cfg_get(cfg, "PG_CONN",
        "host=localhost port=5432 dbname=postgres user=postgres password=Admin12345");
    const std::string zmq_bind     = cfg_get(cfg, "ZMQ_BIND",
        "tcp://127.0.0.1:5555");
    const int agg_interval_sec     = std::stoi(cfg_get(cfg, "AGG_INTERVAL_SEC", "300"));
    const int noise_query_min      = std::stoi(cfg_get(cfg, "NOISE_QUERY_MIN",  "10"));
    const std::string epanet_inp   = cfg_get(cfg, "EPANET_INP", "epanet/demo.inp");

    println("[Main] 配置: ZMQ_BIND={} AGG_INTERVAL={}s EPANET_INP={}",
                 zmq_bind, agg_interval_sec, epanet_inp);

    // --- 初始化 ZeroMQ Publisher ---
    std::optional<waternet::zmq_pub::Publisher> publisher;
    try {
        publisher.emplace(zmq_bind);
    } catch (const std::exception& ex) {
        println("[Main] FATAL ZeroMQ 初始化失败: {}", ex.what());
        return 1;
    }

    // --- 测试数据库连接 ---
    const bool db_ok = waternet::pg::test_connection(pg_conn_str);
    if (!db_ok) {
        println("[Main] WARN 数据库不可用，将使用演示数据运行");
    }

    // --- EPANET 配置 ---
    waternet::epanet::EpanetConfig epanet_cfg{
        .inp_file      = epanet_inp,
        .rpt_file      = "epanet/demo.rpt",
        .out_file      = "epanet/demo.out",
        .duration_sec  = 3600,
        .hyd_step_sec  = 300,
    };

    println("[Main] 引擎启动，聚合周期 {}s，按 Ctrl+C 退出", agg_interval_sec);
    println("----------------------------------------------------------------");

    // ============================================================
    // 主计算循环
    // ============================================================
    while (!g_stop.load(std::memory_order_acquire)) {
        const auto loop_start = std::chrono::steady_clock::now();

        println("\n[Main] ===== 新一轮计算开始 =====");

        // --------------------------------------------------
        // Step 1: 从 PostgreSQL 拉取数据
        // --------------------------------------------------
        auto noise_records = db_ok
            ? waternet::pg::fetch_noise_records(pg_conn_str, noise_query_min)
            : std::vector<waternet::noise::NoiseRecord>{};

        auto device_metas  = db_ok
            ? waternet::pg::fetch_device_meta(pg_conn_str)
            : std::vector<waternet::pg::DeviceMeta>{};

        auto [zone_map, type_map] = waternet::pg::build_device_maps(device_metas);

        // --------------------------------------------------
        // Step 2: 声波降噪
        // --------------------------------------------------
        std::vector<waternet::noise::DenoisedFeature> noise_features;
        if (!noise_records.empty()) {
            noise_features = waternet::noise::denoise_batch(noise_records);
            println("[Main] 降噪完成: {} 台设备特征提取完毕",
                         noise_features.size());
        } else {
            println("[Main] INFO 无噪声数据，跳过降噪步骤");
        }

        // --------------------------------------------------
        // Step 3: 加载管网拓扑（DB 或演示管网）
        // --------------------------------------------------
        waternet::hydraulic::Network network;
        if (db_ok) {
            auto opt_net = waternet::pg::fetch_network(pg_conn_str);
            network = opt_net.value_or(waternet::hydraulic::build_demo_network());
        } else {
            network = waternet::hydraulic::build_demo_network();
            println("[Main] INFO 使用内置演示管网（三环拓扑）");
        }

        // --------------------------------------------------
        // Step 4 & 5: 水力平差 + EPANET 仿真（含 Fallback）
        // --------------------------------------------------
        const auto sim_result = waternet::epanet::run_simulation(epanet_cfg, network);
        println("[Main] 仿真完成: {} nodes={} links={} source={}",
                     sim_result.message,
                     sim_result.nodes.size(),
                     sim_result.links.size(),
                     sim_result.from_epanet ? "EPANET" : "HardyCross");

        // --------------------------------------------------
        // Step 6: 构造推送消息 + 异常检测
        // --------------------------------------------------
        const auto summaries = waternet::epanet::extract_summary(sim_result);
        const auto payloads  = waternet::zmq_pub::build_payloads(
            summaries,
            agg_interval_sec,
            zone_map,
            type_map);

        // --------------------------------------------------
        // Step 7: ZeroMQ 推送
        // --------------------------------------------------
        if (!payloads.empty()) {
            const auto sent = publisher->publish_batch(payloads);
            println("[Main] ZMQ 推送: {}/{} 条成功", sent, payloads.size());
        } else {
            println("[Main] WARN 无可推送的消息（summaries 为空）");
        }

        // --------------------------------------------------
        // 等待下一个聚合周期（支持信号中断）
        // --------------------------------------------------
        const auto loop_end     = std::chrono::steady_clock::now();
        const auto elapsed_ms   = std::chrono::duration_cast<std::chrono::milliseconds>(
                                      loop_end - loop_start).count();
        const auto sleep_ms     = std::max(0LL,
            static_cast<long long>(agg_interval_sec) * 1000LL - elapsed_ms);

        println("[Main] 本轮耗时 {}ms，等待 {}ms 后进入下一轮",
                     elapsed_ms, sleep_ms);

        // 分段等待，保证信号能及时响应
        const auto wake_at = std::chrono::steady_clock::now()
                             + std::chrono::milliseconds(sleep_ms);
        while (!g_stop.load(std::memory_order_acquire)
               && std::chrono::steady_clock::now() < wake_at)
        {
            std::this_thread::sleep_for(std::chrono::milliseconds(100));
        }
    }

    // ============================================================
    // 优雅退出
    // ============================================================
    println("\n[Main] 正在关闭 ZeroMQ Socket...");
    publisher->close();
    println("[Main] WaterNet C++ 引擎已安全退出");
    return 0;
}
