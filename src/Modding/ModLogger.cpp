/*
 * PvZ-SMAPI (LawnLoader) — SMAPI-style Structured Logger Implementation
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ModLogger.h"

#include <chrono>
#include <cstdio>
#include <ctime>
#include <filesystem>
#include <format>

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace PvzMod
{

static uint64_t NowEpochMs()
{
	using namespace std::chrono;
	return static_cast<uint64_t>(duration_cast<milliseconds>(system_clock::now().time_since_epoch()).count());
}

static std::string FormatTimestamp(uint64_t ms)
{
	std::time_t secs = static_cast<std::time_t>(ms / 1000);
	std::tm tmBuf{};
#ifdef _WIN32
	localtime_s(&tmBuf, &secs);
#else
	localtime_r(&secs, &tmBuf);
#endif
	char buf[32];
	std::snprintf(buf, sizeof(buf), "%02d:%02d:%02d.%03u",
		tmBuf.tm_hour, tmBuf.tm_min, tmBuf.tm_sec, static_cast<unsigned>(ms % 1000));
	return buf;
}

ModLogger& ModLogger::Instance()
{
	static ModLogger sInstance;
	return sInstance;
}

ModLogger::~ModLogger()
{
	Shutdown();
}

const char* ModLogger::LevelName(LogLevel level) noexcept
{
	switch (level)
	{
	case LogLevel::Trace: return "TRACE";
	case LogLevel::Debug: return "DEBUG";
	case LogLevel::Info:  return "INFO";
	case LogLevel::Warn:  return "WARN";
	case LogLevel::Error: return "ERROR";
	case LogLevel::Alert: return "ALERT";
	}
	return "INFO";
}

void ModLogger::InitFile(const std::string& logDir)
{
	std::scoped_lock lock(mMutex);
	if (mFile)
	{
		std::fclose(mFile);
		mFile = nullptr;
	}

	std::error_code ec;
	std::filesystem::path dir(logDir);
	std::filesystem::create_directories(dir, ec);

	const auto latest = dir / "smapi-latest.log";
	const auto prev = dir / "smapi-prev.log";
	if (std::filesystem::exists(latest, ec))
	{
		std::filesystem::remove(prev, ec);
		std::filesystem::rename(latest, prev, ec);
	}

	mFile = std::fopen(latest.string().c_str(), "wb");
}

void ModLogger::Shutdown()
{
	std::scoped_lock lock(mMutex);
	if (mFile)
	{
		std::fflush(mFile);
		std::fclose(mFile);
		mFile = nullptr;
	}
}

void ModLogger::Log(LogLevel level, std::string_view source, std::string_view message)
{
	LogEntry entry;
	std::vector<SinkFn> sinksCopy;

	{
		std::scoped_lock lock(mMutex);
		entry.seq = mNextSeq++;
		entry.timestampMs = NowEpochMs();
		entry.level = level;
		entry.source = std::string(source);
		entry.message = std::string(message);

		mRing.push_back(entry);
		while (mRing.size() > kMaxRingEntries)
			mRing.pop_front();

		if (mFile)
		{
			std::string line = std::format("[{} {} {:<5}] {}\n",
				FormatTimestamp(entry.timestampMs), entry.source, LevelName(entry.level), entry.message);
			std::fwrite(line.data(), 1, line.size(), mFile);
			if (level >= LogLevel::Info)
				std::fflush(mFile);
		}

		sinksCopy.reserve(mSinks.size());
		for (const auto& [id, fn] : mSinks)
			sinksCopy.push_back(fn);
	}

#ifdef __ANDROID__
	int prio = ANDROID_LOG_INFO;
	switch (level)
	{
	case LogLevel::Trace: prio = ANDROID_LOG_VERBOSE; break;
	case LogLevel::Debug: prio = ANDROID_LOG_DEBUG; break;
	case LogLevel::Info:  prio = ANDROID_LOG_INFO; break;
	case LogLevel::Warn:  prio = ANDROID_LOG_WARN; break;
	case LogLevel::Error:
	case LogLevel::Alert: prio = ANDROID_LOG_ERROR; break;
	}
	__android_log_print(prio, "PvZ-SMAPI", "[%s] %s", entry.source.c_str(), entry.message.c_str());
#endif

	for (const auto& fn : sinksCopy)
	{
		if (fn) fn(entry);
	}
}

uint64_t ModLogger::AddSink(SinkFn sink)
{
	std::scoped_lock lock(mMutex);
	uint64_t id = mNextSinkId++;
	mSinks.emplace_back(id, std::move(sink));
	return id;
}

void ModLogger::RemoveSink(uint64_t sinkId)
{
	std::scoped_lock lock(mMutex);
	std::erase_if(mSinks, [sinkId](const auto& pair) { return pair.first == sinkId; });
}

std::vector<LogEntry> ModLogger::GetRecentEntries(size_t maxCount) const
{
	std::scoped_lock lock(mMutex);
	std::vector<LogEntry> out;
	if (mRing.empty()) return out;
	size_t start = mRing.size() > maxCount ? mRing.size() - maxCount : 0;
	out.reserve(mRing.size() - start);
	for (size_t i = start; i < mRing.size(); ++i)
		out.push_back(mRing[i]);
	return out;
}

std::vector<LogEntry> ModLogger::GetEntriesSince(uint64_t afterSeq) const
{
	std::scoped_lock lock(mMutex);
	std::vector<LogEntry> out;
	for (const auto& entry : mRing)
	{
		if (entry.seq > afterSeq)
			out.push_back(entry);
	}
	return out;
}

void ModLogger::ClearRing()
{
	std::scoped_lock lock(mMutex);
	mRing.clear();
}

} // namespace PvzMod
