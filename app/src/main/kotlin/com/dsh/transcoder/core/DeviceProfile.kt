package com.dsh.transcoder.core

import android.app.ActivityManager
import android.content.Context
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

enum class DeviceTier(val label: String) {
    HIGH("高性能"),
    MID("均衡"),
    LOW("省电"),
}

enum class DeviceThreadMode { AUTO, MANUAL, FULL }

enum class DeviceResolutionPolicy(val label: String) {
    AUTO("自动"),
    ORIGINAL("原画"),
    P1080("1080p"),
    P720("720p"),
    P480("480p"),
}

private const val GIB = 1024.0 * 1024.0 * 1024.0

/** 根据 CPU 核数与内存估算设备档位。 */
fun deviceTierFor(cpuCores: Int, totalRamBytes: Long): DeviceTier {
    val gib = totalRamBytes / GIB
    val low = cpuCores <= 4 || (totalRamBytes > 0L && gib < 5.0)
    if (low) return DeviceTier.LOW
    val high = totalRamBytes > 0L && gib >= 7.0 && cpuCores >= 8
    return if (high) DeviceTier.HIGH else DeviceTier.MID
}

/** 自动线程数：给系统/界面留出余量，并按档位封顶。 */
fun recommendedThreadsFor(cpuCores: Int, tier: DeviceTier): Int {
    val cores = cpuCores.coerceAtLeast(1)
    val cap = when (tier) {
        DeviceTier.LOW -> 4
        DeviceTier.MID -> 6
        DeviceTier.HIGH -> 8
    }
    val reserve = if (cores >= 4) 1 else 0
    return (cores - reserve).coerceIn(1, cap).coerceAtMost(cores)
}

data class DeviceSettings(
    val autoAdapt: Boolean = true,
    val threadMode: DeviceThreadMode = DeviceThreadMode.AUTO,
    val manualThreads: Int = 4,
    val resolutionPolicy: DeviceResolutionPolicy = DeviceResolutionPolicy.AUTO,
) {
    fun maxThreads(profile: DeviceProfile?): Int {
        val cores = profile?.cpuCores ?: Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        return cores.coerceIn(1, 16)
    }

    /** 全速模式使用的 CPU 全部逻辑核心数，不套设备档位与 16 线程封顶。 */
    fun fullThreads(profile: DeviceProfile?): Int =
        (profile?.cpuCores ?: Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)

    fun effectiveThreads(profile: DeviceProfile?): Int {
        return when (threadMode) {
            DeviceThreadMode.AUTO -> {
                val maxThreads = maxThreads(profile)
                val cores = profile?.cpuCores ?: Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
                val tier = profile?.tier ?: deviceTierFor(cores, 0L)
                recommendedThreadsFor(cores, tier).coerceIn(1, maxThreads)
            }
            DeviceThreadMode.MANUAL -> manualThreads.coerceIn(1, maxThreads(profile))
            DeviceThreadMode.FULL -> fullThreads(profile)
        }
    }

    /**
     * 根据全局“分辨率上限”和可选的设备自动上限，选出适合当前视频的分辨率选项。
     * policy=AUTO 时只在 useDeviceCap=true 时使用设备档位上限；显式上限总是生效。
     */
    fun resolutionOption(
        info: VideoInfo,
        profile: DeviceProfile?,
        useDeviceCap: Boolean,
    ): ResolutionOption {
        val cap = when (resolutionPolicy) {
            DeviceResolutionPolicy.AUTO ->
                if (useDeviceCap) profile?.resolutionCapShortSide ?: 0 else 0
            DeviceResolutionPolicy.ORIGINAL -> 0
            DeviceResolutionPolicy.P1080 -> 1080
            DeviceResolutionPolicy.P720 -> 720
            DeviceResolutionPolicy.P480 -> 480
        }
        if (cap <= 0) return ResolutionOption.ORIGINAL
        if (info.shortSide <= cap) return ResolutionOption.ORIGINAL
        return listOf(ResolutionOption.P1080, ResolutionOption.P720, ResolutionOption.P480)
            .filter { it.shortSide <= cap && it.shortSide <= info.shortSide }
            .maxByOrNull { it.shortSide }
            ?: ResolutionOption.ORIGINAL
    }
}

data class DeviceProfile(
    val cpuCores: Int,
    val totalRamBytes: Long,
    val tier: DeviceTier,
    val recommendedThreads: Int,
    val recommendedCodec: TargetCodec,
    /** 0 表示不限制原画分辨率 */
    val resolutionCapShortSide: Int,
    val bitrateFactor: Float,
    val hardwareH264: Boolean,
    val hardwareHevc: Boolean,
    val hardwareAv1: Boolean,
) {
    val ramLabel: String
        get() = if (totalRamBytes > 0L) {
            val gib = totalRamBytes / GIB
            if (gib >= 1.0) String.format(Locale.US, "%.0f GB", gib) else String.format(Locale.US, "%.1f GB", gib)
        } else {
            "内存未知"
        }

    val summary: String
        get() = "$cpuCores 核 · $ramLabel RAM · ${tier.label} · 推荐 $recommendedThreads 线程"

    val codecAdvice: String
        get() = "首选 ${recommendedCodec.shortLabel}${if (resolutionCapShortSide > 0) " · 上限 ${resolutionCapShortSide}p" else ""}"

    val hardwareAdvice: String
        get() {
            val list = buildList {
                if (hardwareH264) add("H.264")
                if (hardwareHevc) add("H.265")
                if (hardwareAv1) add("AV1")
            }
            return if (list.isEmpty()) "无硬件编码器，使用软件编码" else "硬件编码：${list.joinToString(" / ")}"
        }
}

object DevicePrefsStore {
    private const val PREFS = "transcoder_device"
    private const val KEY_AUTO = "auto_adapt"
    private const val KEY_THREAD_MODE = "thread_mode"
    private const val KEY_THREADS = "manual_threads"
    private const val KEY_RESOLUTION_POLICY = "resolution_policy"

    fun load(context: Context): DeviceSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val threadMode = runCatching {
            DeviceThreadMode.valueOf(prefs.getString(KEY_THREAD_MODE, DeviceThreadMode.AUTO.name)!!)
        }.getOrDefault(DeviceThreadMode.AUTO)
        val policy = runCatching {
            DeviceResolutionPolicy.valueOf(
                prefs.getString(KEY_RESOLUTION_POLICY, DeviceResolutionPolicy.AUTO.name)!!,
            )
        }.getOrDefault(DeviceResolutionPolicy.AUTO)
        return DeviceSettings(
            autoAdapt = prefs.getBoolean(KEY_AUTO, true),
            threadMode = threadMode,
            manualThreads = prefs.getInt(KEY_THREADS, 4).coerceIn(1, 16),
            resolutionPolicy = policy,
        )
    }

    fun save(context: Context, settings: DeviceSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO, settings.autoAdapt)
            .putString(KEY_THREAD_MODE, settings.threadMode.name)
            .putInt(KEY_THREADS, settings.manualThreads.coerceIn(1, 16))
            .putString(KEY_RESOLUTION_POLICY, settings.resolutionPolicy.name)
            .apply()
    }
}

object DeviceDetector {
    fun detect(
        context: Context,
        encoders: EncoderSupport = VideoProbe.queryEncoders(),
    ): DeviceProfile {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        var totalRam = 0L
        runCatching {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memoryInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memoryInfo)
            totalRam = memoryInfo.totalMem.coerceAtLeast(0L)
        }
        val tier = deviceTierFor(cores, totalRam)
        val recommendedThreads = recommendedThreadsFor(cores, tier)
        val gib = totalRam / GIB
        val resolutionCap = when (tier) {
            DeviceTier.HIGH -> 0
            DeviceTier.MID -> 1080
            DeviceTier.LOW -> if ((totalRam > 0L && gib < 3.0) || cores <= 2) 480 else 720
        }
        val bitrateFactor = when (tier) {
            DeviceTier.HIGH -> 1.0f
            DeviceTier.MID -> 0.94f
            DeviceTier.LOW -> 0.85f
        }
        val hwH264 = encoders.isHardware(TargetCodec.H264)
        val hwHevc = encoders.isHardware(TargetCodec.HEVC)
        val hwAv1 = encoders.isHardware(TargetCodec.AV1)
        val recommendedCodec = when {
            hwH264 -> TargetCodec.H264
            hwHevc -> TargetCodec.HEVC
            hwAv1 -> TargetCodec.AV1
            encoders.hasAny(TargetCodec.H264) -> TargetCodec.H264
            else -> encoders.firstAvailable(listOf(TargetCodec.H264, TargetCodec.HEVC, TargetCodec.AV1))
        }
        return DeviceProfile(
            cpuCores = cores,
            totalRamBytes = totalRam,
            tier = tier,
            recommendedThreads = recommendedThreads,
            recommendedCodec = recommendedCodec,
            resolutionCapShortSide = resolutionCap,
            bitrateFactor = bitrateFactor,
            hardwareH264 = hwH264,
            hardwareHevc = hwHevc,
            hardwareAv1 = hwAv1,
        )
    }
}
