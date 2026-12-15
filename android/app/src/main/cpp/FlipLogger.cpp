#include "FlipLogger.h"

#include <android/log.h>
#include <chrono>
#include <cstdarg>
#include <cstdio>
#include <ctime>
#include <deque>
#include <mutex>
#include <sstream>

namespace flip {

namespace {
constexpr size_t kMaxLogLines = 1200;
std::mutex gLogMutex;
std::deque<std::string> gLogBuffer;

int ToAndroidPriority(LogSeverity sev) {
    switch (sev) {
        case LogSeverity::Debug: return ANDROID_LOG_DEBUG;
        case LogSeverity::Info:  return ANDROID_LOG_INFO;
        case LogSeverity::Warn:  return ANDROID_LOG_WARN;
        case LogSeverity::Error: return ANDROID_LOG_ERROR;
    }
    return ANDROID_LOG_INFO;
}

const char* SeverityLabel(LogSeverity sev) {
    switch (sev) {
        case LogSeverity::Debug: return "D";
        case LogSeverity::Info:  return "I";
        case LogSeverity::Warn:  return "W";
        case LogSeverity::Error: return "E";
    }
    return "I";
}
} // namespace

void FlipLogger::Log(LogSeverity severity, const char* tag, const char* fmt, ...) {
    char buf[1024];
    va_list args;
    va_start(args, fmt);
    vsnprintf(buf, sizeof(buf), fmt, args);
    va_end(args);
    LogV(severity, tag, buf);
}

void FlipLogger::LogV(LogSeverity severity, const char* tag, const char* msg) {
    __android_log_print(ToAndroidPriority(severity), tag ? tag : "FlipNative", "%s", msg ? msg : "");

    auto now = std::chrono::system_clock::now();
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(now.time_since_epoch()) % 1000;
    std::time_t t = std::chrono::system_clock::to_time_t(now);
    std::tm tmBuf{};
    localtime_r(&t, &tmBuf);

    char timeStr[32];
    snprintf(timeStr, sizeof(timeStr), "%02d:%02d:%02d.%03d",
             tmBuf.tm_hour, tmBuf.tm_min, tmBuf.tm_sec, static_cast<int>(ms.count()));

    std::string line = std::string("[") + timeStr + "] [" + SeverityLabel(severity) + "/" +
                       (tag ? tag : "FlipNative") + "] " + (msg ? msg : "");

    std::lock_guard<std::mutex> lock(gLogMutex);
    if (gLogBuffer.size() >= kMaxLogLines) {
        gLogBuffer.pop_front();
    }
    gLogBuffer.push_back(std::move(line));
}

std::string FlipLogger::DumpLogs() {
    std::lock_guard<std::mutex> lock(gLogMutex);
    std::ostringstream oss;
    for (const auto& line : gLogBuffer) {
        oss << line << "\n";
    }
    return oss.str();
}

void FlipLogger::Clear() {
    std::lock_guard<std::mutex> lock(gLogMutex);
    gLogBuffer.clear();
}

} // namespace flip
