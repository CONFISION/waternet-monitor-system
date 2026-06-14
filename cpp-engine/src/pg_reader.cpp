/**
 * @file    pg_reader.cpp
 * @brief   PostgreSQL 数据读取模块 —— 实现
 *
 * 依赖：libpqxx >= 7.x（C++17/20 API）
 * 所有数据库操作均使用只读事务（pqxx::read_transaction），无写入权限。
 * 参数化查询（exec_params）防止 SQL 注入。
 *
 * 异常处理策略：
 *   - pqxx::broken_connection → 打印警告后返回空容器（主程序走 Fallback）
 *   - pqxx::sql_error         → 打印错误后返回空容器
 *   - 其他异常                → 向上传播（程序级错误）
 *
 * @see pg_reader.h
 */
#include "pg_reader.h"

#include <format>
#include "wn_print.h"
#include <stdexcept>

// libpqxx 头文件（通过 CMake target_link_libraries 引入）
#include <pqxx/pqxx>

namespace waternet::pg {

// ============================================================
// 连接测试
// ============================================================

bool test_connection(const std::string& conn_str) {
    try {
        pqxx::connection conn(conn_str);
        const bool ok = conn.is_open();
        if (ok) {
            println("[PgReader] INFO 数据库连接成功: {}",
                         conn.dbname());
        }
        return ok;
    } catch (const pqxx::broken_connection& ex) {
        println("[PgReader] WARN 数据库连接失败: {}", ex.what());
        return false;
    } catch (const std::exception& ex) {
        println("[PgReader] ERROR 连接异常: {}", ex.what());
        return false;
    }
}

// ============================================================
// 查询噪声采样数据
// ============================================================

std::vector<noise::NoiseRecord> fetch_noise_records(const std::string& conn_str,
                                                     int minutes) {
    std::vector<noise::NoiseRecord> records;

    try {
        pqxx::connection conn(conn_str);
        pqxx::read_transaction txn(conn);

        // 参数化查询，避免 SQL 注入；minutes 以整型传入
        const auto rows = txn.exec_params(
            R"(
            SELECT device_id,
                   COALESCE(noise_freq, 100.0) AS noise_freq,
                   noise_db
              FROM device_noise_data
             WHERE collect_time >= NOW() - ($1 || ' minutes')::INTERVAL
               AND noise_db IS NOT NULL
             ORDER BY device_id, collect_time
            )",
            minutes);

        records.reserve(rows.size());
        for (const auto& row : rows) {
            records.push_back(noise::NoiseRecord{
                .device_id  = row[0].as<std::string>(),
                .noise_freq = row[1].as<double>(),
                .noise_db   = row[2].as<double>(),
            });
        }

        println("[PgReader] INFO 查询噪声记录: {} 条（最近 {} 分钟）",
                     records.size(), minutes);
    } catch (const pqxx::broken_connection& ex) {
        println("[PgReader] WARN 数据库断连，返回空噪声记录: {}", ex.what());
    } catch (const pqxx::sql_error& ex) {
        println("[PgReader] ERROR SQL 错误 [{}]: {}", ex.sqlstate(), ex.what());
    }

    return records;
}

// ============================================================
// 查询设备元信息
// ============================================================

std::vector<DeviceMeta> fetch_device_meta(const std::string& conn_str) {
    std::vector<DeviceMeta> metas;

    try {
        pqxx::connection conn(conn_str);
        pqxx::read_transaction txn(conn);

        const auto rows = txn.exec(
            R"(
            SELECT device_id,
                   COALESCE(zone_id, 1)        AS zone_id,
                   COALESCE(device_type, 1)    AS device_type,
                   device_id                   AS device_name
              FROM pipe_device
             WHERE is_delete = false
             ORDER BY device_id
            )");

        metas.reserve(rows.size());
        for (const auto& row : rows) {
            metas.push_back(DeviceMeta{
                .device_id   = row[0].as<std::string>(),
                .zone_id     = row[1].as<int>(),
                .device_type = static_cast<short>(row[2].as<int>()),
                .device_name = row[3].as<std::string>(),
            });
        }

        println("[PgReader] INFO 查询设备元信息: {} 台", metas.size());
    } catch (const pqxx::broken_connection& ex) {
        println("[PgReader] WARN 数据库断连，返回空设备列表: {}", ex.what());
    } catch (const pqxx::sql_error& ex) {
        println("[PgReader] ERROR SQL 错误 [{}]: {}", ex.sqlstate(), ex.what());
    }

    return metas;
}

// ============================================================
// 从 pipe_topology 构造管网拓扑
// ============================================================

std::optional<hydraulic::Network> fetch_network(const std::string& conn_str) {
    try {
        pqxx::connection conn(conn_str);
        pqxx::read_transaction txn(conn);

        // 查询管段（含两端节点的设备信息）
        const auto pipe_rows = txn.exec(
            R"(
            SELECT pt.pipe_id::text,
                   pt.node_start,
                   pt.node_end,
                   300.0                                        AS length_m,
                   COALESCE(pt.pipe_diameter / 1000.0, 0.15)   AS diameter_m,
                   0.00026                                      AS roughness
              FROM pipe_topology pt
         LEFT JOIN pipe_device   pd ON pd.device_id = pt.node_start
             ORDER BY pt.pipe_id
            )");

        if (pipe_rows.empty()) {
            println("[PgReader] INFO pipe_topology 为空，使用演示管网");
            return std::nullopt;
        }

        // 查询节点（需水量从 device_flow_press 最新记录估算）
        const auto node_rows = txn.exec(
            R"(
            SELECT pd.device_id,
                   COALESCE(pd.zone_id, 1)    AS zone_id,
                   0.008                      AS demand_m3s,
                   30.0                       AS head_m,
                   false                      AS is_reservoir
              FROM pipe_device pd
             WHERE pd.is_delete = false
             ORDER BY pd.device_id
            )");

        hydraulic::Network net;

        net.pipes.reserve(pipe_rows.size());
        for (const auto& row : pipe_rows) {
            net.pipes.push_back(hydraulic::Pipe{
                .id          = row[0].as<std::string>(),
                .node_start  = row[1].as<std::string>(),
                .node_end    = row[2].as<std::string>(),
                .length_m    = row[3].as<double>(),
                .diameter_m  = row[4].as<double>(),
                .roughness   = row[5].as<double>(),
                .flow_m3s    = 0.01,  // 初始假设值（m³/s）
            });
        }

        net.nodes.reserve(node_rows.size());
        for (const auto& row : node_rows) {
            net.nodes.push_back(hydraulic::Node{
                .id           = row[0].as<std::string>(),
                .demand_m3s   = row[2].as<double>(),
                .head_m       = row[3].as<double>(),
                .is_reservoir = row[4].as<bool>(),
            });
        }

        // 环路由数据库拓扑自动推断（简化：每三条连续管段构成一个环路）
        // 实际项目中应从 pipe_topology 的环路标记列读取
        if (net.pipes.size() >= 3) {
            for (std::size_t i = 0; i + 2 < net.pipes.size(); i += 3) {
                net.loops.push_back({
                    net.pipes[i].id,
                    net.pipes[i + 1].id,
                    net.pipes[i + 2].id,
                });
            }
        }

        println("[PgReader] INFO 从数据库加载管网: {} 管段, {} 节点, {} 环路",
                     net.pipes.size(), net.nodes.size(), net.loops.size());
        return net;

    } catch (const pqxx::broken_connection& ex) {
        println("[PgReader] WARN 数据库断连，无法加载管网拓扑: {}", ex.what());
        return std::nullopt;
    } catch (const pqxx::sql_error& ex) {
        println("[PgReader] ERROR SQL 错误 [{}]: {}", ex.sqlstate(), ex.what());
        return std::nullopt;
    }
}

// ============================================================
// DeviceMeta → 快速查找 Map
// ============================================================

std::pair<std::unordered_map<std::string, int>,
          std::unordered_map<std::string, short>>
build_device_maps(const std::vector<DeviceMeta>& metas) {
    std::unordered_map<std::string, int>   zone_map;
    std::unordered_map<std::string, short> type_map;
    zone_map.reserve(metas.size());
    type_map.reserve(metas.size());

    for (const auto& m : metas) {
        zone_map[m.device_id] = m.zone_id;
        type_map[m.device_id] = m.device_type;
    }
    return {std::move(zone_map), std::move(type_map)};
}

} // namespace waternet::pg
