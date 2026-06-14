/**
 * @file    wn_print.h
 * @brief   MinGW (GCC 16 + Windows) 兼容性补丁：替代 <print>
 *
 * 问题根因：
 *   C++23 <print> 中的 std::println 依赖
 *     std::__open_terminal(_iobuf*)
 *     std::__write_to_terminal(void*, std::span<char,...>)
 *   两个函数在 MinGW 的 Windows 运行时中尚未实现，导致链接失败。
 *
 * 解决方案：
 *   绕过 <print>，改用 std::format + std::fputs(stdout)，
 *   行为与 std::println 完全一致（线程安全由 fputs/fflush 保证）。
 *
 * 用法：
 *   将所有源文件中的 #include <print> 替换为 #include "wn_print.h"
 *   将 std::println(...) 替换为 println(...)（去掉 std:: 前缀）
 */
#pragma once

#include <cstdio>
#include <format>
#include <string>

/**
 * @brief  带换行的格式化输出（替代 std::println）
 *
 * 等价于 std::println(fmt, args...)，通过 fputs 输出到 stdout。
 */
template<typename... Args>
inline void println(std::format_string<Args...> fmt, Args&&... args) {
    std::string s = std::format(fmt, std::forward<Args>(args)...);
    s += '\n';
    std::fputs(s.c_str(), stdout);
    std::fflush(stdout);
}

/**
 * @brief  输出空行（替代 std::println()）
 */
inline void println() {
    std::fputc('\n', stdout);
    std::fflush(stdout);
}
