/*
 * PvZ-SMAPI (LawnLoader) — SMAPI-style Structured Logger
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODLOGGER_H
#define PVZP_MODDING_MODLOGGER_H

#include <cstdint>
#include <deque>
#include <functional>
#include <mutex>
#include <string>
#include <string_view>
#include <vector>

namespace PvzMod
{

enum class LogLevel : uint8_t
{
	Trace = 0,
	Debug = 1,
	Info  = 2,
	Warn  = 3,
	Error = 4,
	Alert = 5
};

struct LogEntry
{
	uint64_t seq = 0;
	uint64_t timestampMs = 0;
	LogLevel level = LogLevel::Info;
	std::string source;
	std::string message;
};

class ModLogger
{
public:
	static constexpr size_t kMaxRingEntries = 2000;
	using SinkFn = std::function<void(const LogEntry&)>;

	static ModLogger& Instance();

	void InitFile(const std::string& logDir);
	void Shutdown();

	void Log(LogLevel level, std::string_view source, std::string_view message);
	void Trace(std::string_view src, std::string_view msg) { Log(LogLevel::Trace, src, msg); }
	void Debug(std::string_view src, std::string_view msg) { Log(LogLevel::Debug, src, msg); }
	void Info(std::string_view src, std::string_view msg)  { Log(LogLevel::Info, src, msg); }
	void Warn(std::string_view src, std::string_view msg)  { Log(LogLevel::Warn, src, msg); }
	void Error(std::string_view src, std::string_view msg) { Log(LogLevel::Error, src, msg); }
	void Alert(std::string_view src, std::string_view msg) { Log(LogLevel::Alert, src, msg); }

	uint64_t AddSink(SinkFn sink);
	void RemoveSink(uint64_t sinkId);

	std::vector<LogEntry> GetRecentEntries(size_t maxCount = 200) const;
	std::vector<LogEntry> GetEntriesSince(uint64_t afterSeq) const;
	void ClearRing();

	static const char* LevelName(LogLevel level) noexcept;

private:
	ModLogger() = default;
	~ModLogger();

	mutable std::mutex mMutex;
	std::deque<LogEntry> mRing;
	uint64_t mNextSeq = 1;
	uint64_t mNextSinkId = 1;
	std::vector<std::pair<uint64_t, SinkFn>> mSinks;
	FILE* mFile = nullptr;
};

} // namespace PvzMod

#endif // PVZP_MODDING_MODLOGGER_H
