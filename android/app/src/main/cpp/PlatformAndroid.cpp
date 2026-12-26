#include "Platform.h"
#include "FlipLogger.h"
#include "FlipCoreEngine.h"

#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <dlfcn.h>
#include <mutex>
#include <string>
#include <sys/stat.h>
#include <thread>
#include <unistd.h>

namespace melonDS::Platform {

struct FileHandle {
    FILE* fp = nullptr;
};

struct Thread {
    std::thread handle;
};

struct Semaphore {
    std::mutex mtx;
    std::condition_variable cv;
    int count = 0;
};

struct Mutex {
    std::mutex mtx;
};

struct DynamicLibrary {
    void* handle = nullptr;
};

static std::string gLocalDataDir;
static std::atomic<bool> gMicBlowActive{false};
static std::atomic<int> gMicSourceMode{1}; // 0=off, 1=blow, 2=device mic
static std::atomic<float> gMicGain{1.0f};
static std::mutex gMicQueueMutex;
static std::deque<s16> gMicQueue;
static uint32_t gMicNoiseSeed = 0x1337C0DE;

void SetFlipLocalDataDir(const std::string& dir) {
    gLocalDataDir = dir;
}

void SetFlipMicBlow(bool active) {
    gMicBlowActive.store(active, std::memory_order_relaxed);
}

void SetFlipMicGain(float gain) {
    if (gain < 0.1f) gain = 0.1f;
    if (gain > 4.0f) gain = 4.0f;
    gMicGain.store(gain, std::memory_order_relaxed);
}

void SetFlipMicSource(int mode) {
    gMicSourceMode.store(mode, std::memory_order_relaxed);
    if (mode != 1) gMicBlowActive.store(false, std::memory_order_relaxed);
    if (mode != 2) {
        std::lock_guard<std::mutex> lock(gMicQueueMutex);
        gMicQueue.clear();
    }
}

void PushFlipMicPcm(const s16* samples, int count) {
    if (!samples || count <= 0) return;
    std::lock_guard<std::mutex> lock(gMicQueueMutex);
    for (int i = 0; i < count; ++i) gMicQueue.push_back(samples[i]);
    constexpr size_t kMaxQueued = 96000; // ~6 seconds at 16 kHz
    while (gMicQueue.size() > kMaxQueued) gMicQueue.pop_front();
}

void SignalStop(StopReason reason, void* userdata) {
    flip::FlipLogger::Log(flip::LogSeverity::Info, "FlipCore", "Core SignalStop(reason=%d)", static_cast<int>(reason));
    if (userdata) {
        static_cast<flip::FlipCoreEngine*>(userdata)->OnCoreStop(static_cast<int>(reason));
    }
}

std::string GetLocalFilePath(const std::string& filename) {
    if (gLocalDataDir.empty()) return filename;
    if (!filename.empty() && filename[0] == '/') return filename;
    return gLocalDataDir + "/" + filename;
}

static const char* ModeToFopen(FileMode mode) {
    bool r = (mode & FileMode::Read) != 0;
    bool w = (mode & FileMode::Write) != 0;
    bool preserve = (mode & FileMode::Preserve) != 0;
    bool append = (mode & FileMode::Append) != 0;
    bool text = (mode & FileMode::Text) != 0;

    if (append) {
        if (r) return text ? "a+" : "a+b";
        return text ? "a" : "ab";
    }
    if (r && w) {
        if (preserve) return text ? "r+" : "r+b";
        return text ? "w+" : "w+b";
    }
    if (w) return text ? "w" : "wb";
    return text ? "r" : "rb";
}

FileHandle* OpenFile(const std::string& path, FileMode mode) {
    if (path.empty()) return nullptr;

    bool noCreate = (mode & FileMode::NoCreate) != 0;
    if (noCreate && access(path.c_str(), F_OK) != 0) {
        return nullptr;
    }

    const char* fmode = ModeToFopen(mode);
    FILE* fp = fopen(path.c_str(), fmode);
    if (!fp && (mode & FileMode::Read) && (mode & FileMode::Write) && (mode & FileMode::Preserve) && !noCreate) {
        fp = fopen(path.c_str(), (mode & FileMode::Text) ? "w+" : "w+b");
    }
    if (!fp) return nullptr;

    auto* fh = new FileHandle();
    fh->fp = fp;
    return fh;
}

FileHandle* OpenLocalFile(const std::string& path, FileMode mode) {
    return OpenFile(GetLocalFilePath(path), mode);
}

bool FileExists(const std::string& name) {
    struct stat st{};
    return stat(name.c_str(), &st) == 0 && S_ISREG(st.st_mode);
}

bool LocalFileExists(const std::string& name) {
    return FileExists(GetLocalFilePath(name));
}

bool CheckFileWritable(const std::string& filepath) {
    FILE* fp = fopen(filepath.c_str(), "ab");
    if (!fp) return false;
    fclose(fp);
    return true;
}

bool CheckLocalFileWritable(const std::string& filepath) {
    return CheckFileWritable(GetLocalFilePath(filepath));
}

bool CloseFile(FileHandle* file) {
    if (!file) return false;
    int res = file->fp ? fclose(file->fp) : 0;
    delete file;
    return res == 0;
}

bool IsEndOfFile(FileHandle* file) {
    if (!file || !file->fp) return true;
    return feof(file->fp) != 0;
}

bool FileReadLine(char* str, int count, FileHandle* file) {
    if (!file || !file->fp || !str || count <= 0) return false;
    return fgets(str, count, file->fp) != nullptr;
}

u64 FilePosition(FileHandle* file) {
    if (!file || !file->fp) return 0;
    long pos = ftell(file->fp);
    return pos >= 0 ? static_cast<u64>(pos) : 0;
}

bool FileSeek(FileHandle* file, s64 offset, FileSeekOrigin origin) {
    if (!file || !file->fp) return false;
    int whence = SEEK_SET;
    if (origin == FileSeekOrigin::Current) whence = SEEK_CUR;
    else if (origin == FileSeekOrigin::End) whence = SEEK_END;
    return fseeko(file->fp, static_cast<off_t>(offset), whence) == 0;
}

void FileRewind(FileHandle* file) {
    if (file && file->fp) rewind(file->fp);
}

u64 FileRead(void* data, u64 size, u64 count, FileHandle* file) {
    if (!file || !file->fp || !data) return 0;
    return fread(data, static_cast<size_t>(size), static_cast<size_t>(count), file->fp);
}

bool FileFlush(FileHandle* file) {
    if (!file || !file->fp) return false;
    return fflush(file->fp) == 0;
}

u64 FileWrite(const void* data, u64 size, u64 count, FileHandle* file) {
    if (!file || !file->fp || !data) return 0;
    return fwrite(data, static_cast<size_t>(size), static_cast<size_t>(count), file->fp);
}

u64 FileWriteFormatted(FileHandle* file, const char* fmt, ...) {
    if (!file || !file->fp || !fmt) return 0;
    va_list args;
    va_start(args, fmt);
    int res = vfprintf(file->fp, fmt, args);
    va_end(args);
    return res > 0 ? static_cast<u64>(res) : 0;
}

u64 FileLength(FileHandle* file) {
    if (!file || !file->fp) return 0;
    off_t cur = ftello(file->fp);
    fseeko(file->fp, 0, SEEK_END);
    off_t len = ftello(file->fp);
    fseeko(file->fp, cur, SEEK_SET);
    return len >= 0 ? static_cast<u64>(len) : 0;
}

void Log(LogLevel level, const char* fmt, ...) {
    char buf[1024];
    va_list args;
    va_start(args, fmt);
    vsnprintf(buf, sizeof(buf), fmt, args);
    va_end(args);

    // Strip trailing newline
    size_t len = strlen(buf);
    while (len > 0 && (buf[len - 1] == '\n' || buf[len - 1] == '\r')) {
        buf[--len] = '\0';
    }

    flip::LogSeverity sev = flip::LogSeverity::Info;
    switch (level) {
        case LogLevel::Debug: sev = flip::LogSeverity::Debug; break;
        case LogLevel::Info:  sev = flip::LogSeverity::Info; break;
        case LogLevel::Warn:  sev = flip::LogSeverity::Warn; break;
        case LogLevel::Error: sev = flip::LogSeverity::Error; break;
    }
    flip::FlipLogger::LogV(sev, "DSCore", buf);
}

Thread* Thread_Create(std::function<void()> func) {
    auto* t = new Thread();
    t->handle = std::thread(std::move(func));
    return t;
}

void Thread_Free(Thread* thread) {
    if (!thread) return;
    if (thread->handle.joinable()) {
        thread->handle.join();
    }
    delete thread;
}

void Thread_Wait(Thread* thread) {
    if (thread && thread->handle.joinable()) {
        thread->handle.join();
    }
}

Semaphore* Semaphore_Create() {
    return new Semaphore();
}

void Semaphore_Free(Semaphore* sema) {
    delete sema;
}

void Semaphore_Reset(Semaphore* sema) {
    if (!sema) return;
    std::lock_guard<std::mutex> lock(sema->mtx);
    sema->count = 0;
}

void Semaphore_Wait(Semaphore* sema) {
    if (!sema) return;
    std::unique_lock<std::mutex> lock(sema->mtx);
    sema->cv.wait(lock, [&]() { return sema->count > 0; });
    sema->count--;
}

bool Semaphore_TryWait(Semaphore* sema, int timeout_ms) {
    if (!sema) return false;
    std::unique_lock<std::mutex> lock(sema->mtx);
    if (timeout_ms <= 0) {
        if (sema->count > 0) {
            sema->count--;
            return true;
        }
        return false;
    }
    if (sema->cv.wait_for(lock, std::chrono::milliseconds(timeout_ms), [&]() { return sema->count > 0; })) {
        sema->count--;
        return true;
    }
    return false;
}

void Semaphore_Post(Semaphore* sema, int count) {
    if (!sema) return;
    {
        std::lock_guard<std::mutex> lock(sema->mtx);
        sema->count += count;
    }
    if (count == 1) sema->cv.notify_one();
    else sema->cv.notify_all();
}

Mutex* Mutex_Create() {
    return new Mutex();
}

void Mutex_Free(Mutex* mutex) {
    delete mutex;
}

void Mutex_Lock(Mutex* mutex) {
    if (mutex) mutex->mtx.lock();
}

void Mutex_Unlock(Mutex* mutex) {
    if (mutex) mutex->mtx.unlock();
}

bool Mutex_TryLock(Mutex* mutex) {
    return mutex ? mutex->mtx.try_lock() : false;
}

void Sleep(u64 usecs) {
    std::this_thread::sleep_for(std::chrono::microseconds(usecs));
}

u64 GetMSCount() {
    using namespace std::chrono;
    return static_cast<u64>(duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count());
}

u64 GetUSCount() {
    using namespace std::chrono;
    return static_cast<u64>(duration_cast<microseconds>(steady_clock::now().time_since_epoch()).count());
}

void WriteNDSSave(const u8* savedata, u32 savelen, u32 writeoffset, u32 writelen, void* userdata) {
    if (userdata) {
        static_cast<flip::FlipCoreEngine*>(userdata)->OnSaveWrite(savedata, savelen, writeoffset, writelen);
    }
}

void WriteGBASave(const u8*, u32, u32, u32, void*) {}
void WriteFirmware(const Firmware&, u32, u32, void*) {}
void WriteDateTime(int, int, int, int, int, int, void*) {}

void MP_Begin(void*) {}
void MP_End(void*) {}
int MP_SendPacket(u8*, int, u64, void*) { return 0; }
int MP_RecvPacket(u8*, u64*, void*) { return 0; }
int MP_SendCmd(u8*, int, u64, void*) { return 0; }
int MP_SendReply(u8*, int, u64, u16, void*) { return 0; }
int MP_SendAck(u8*, int, u64, void*) { return 0; }
int MP_RecvHostPacket(u8*, u64*, void*) { return 0; }
u16 MP_RecvReplies(u8*, u64, u16, void*) { return 0; }

int Net_SendPacket(u8*, int, void*) { return 0; }
int Net_RecvPacket(u8*, void*) { return 0; }

void Camera_Start(int, void*) {}
void Camera_Stop(int, void*) {}
void Camera_CaptureFrame(int, u32* frame, int width, int height, bool, void*) {
    if (frame && width > 0 && height > 0) {
        memset(frame, 0, static_cast<size_t>(width) * height * sizeof(u32));
    }
}

void Mic_Start(void*) {}
void Mic_Stop(void*) {}

int Mic_ReadInput(s16* data, int maxlength, void*) {
    if (!data || maxlength <= 0) return 0;
    const int mode = gMicSourceMode.load(std::memory_order_relaxed);
    if (mode == 2) {
        int produced = 0;
        const float gain = gMicGain.load(std::memory_order_relaxed);
        {
            std::lock_guard<std::mutex> lock(gMicQueueMutex);
            while (produced < maxlength && !gMicQueue.empty()) {
                float scaled = static_cast<float>(gMicQueue.front()) * gain;
                if (scaled > 32767.0f) scaled = 32767.0f;
                if (scaled < -32768.0f) scaled = -32768.0f;
                data[produced++] = static_cast<s16>(scaled);
                gMicQueue.pop_front();
            }
        }
        if (produced < maxlength) {
            memset(data + produced, 0, static_cast<size_t>(maxlength - produced) * sizeof(s16));
        }
        return maxlength;
    }
    if (mode == 1 && gMicBlowActive.load(std::memory_order_relaxed)) {
        // Generate synthetic blow white noise (triggers Zelda, Mario Party, Bowser's Inside Story mic!)
        for (int i = 0; i < maxlength; ++i) {
            gMicNoiseSeed = gMicNoiseSeed * 1664525u + 1013904223u;
            data[i] = static_cast<s16>((gMicNoiseSeed >> 16) - 32768);
        }
        return maxlength;
    }
    memset(data, 0, static_cast<size_t>(maxlength) * sizeof(s16));
    return maxlength;
}

AACDecoder* AAC_Init() { return nullptr; }
void AAC_DeInit(AACDecoder*) {}
bool AAC_Configure(AACDecoder*, int, int) { return false; }
bool AAC_DecodeFrame(AACDecoder*, const void*, int, void*, int) { return false; }

bool Addon_KeyDown(KeyType, void*) { return false; }
void Addon_RumbleStart(u32 len, void* userdata) {
    if (userdata) {
        static_cast<flip::FlipCoreEngine*>(userdata)->OnRumbleStart(len);
    }
}
void Addon_RumbleStop(void* userdata) {
    if (userdata) {
        static_cast<flip::FlipCoreEngine*>(userdata)->OnRumbleStop();
    }
}
float Addon_MotionQuery(MotionQueryType, void*) { return 0.0f; }

DynamicLibrary* DynamicLibrary_Load(const char* lib) {
    if (!lib) return nullptr;
    void* h = dlopen(lib, RTLD_NOW);
    if (!h) return nullptr;
    auto* dl = new DynamicLibrary();
    dl->handle = h;
    return dl;
}

void DynamicLibrary_Unload(DynamicLibrary* lib) {
    if (!lib) return;
    if (lib->handle) dlclose(lib->handle);
    delete lib;
}

void* DynamicLibrary_LoadFunction(DynamicLibrary* lib, const char* name) {
    if (!lib || !lib->handle || !name) return nullptr;
    return dlsym(lib->handle, name);
}

} // namespace melonDS::Platform
