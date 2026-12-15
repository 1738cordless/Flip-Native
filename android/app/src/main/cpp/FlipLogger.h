#pragma once

#include <string>
#include <vector>

namespace flip {

enum class LogSeverity {
    Debug = 0,
    Info = 1,
    Warn = 2,
    Error = 3
};

class FlipLogger {
public:
    static void Log(LogSeverity severity, const char* tag, const char* fmt, ...);
    static void LogV(LogSeverity severity, const char* tag, const char* msg);
    static std::string DumpLogs();
    static void Clear();
};

} // namespace flip
