# EV Exhaust Android - R8 / ProGuard release rules

# Preserve readable stack traces (pair with mapping.txt in Play Console).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve manifest-registered application entry points explicitly.
-keep public class com.evexhaust.android.bootstrap.EvExhaustApplication {
    public <init>();
}
-keep public class com.evexhaust.android.MainActivity {
    public <init>();
}
-keep public class com.evexhaust.android.service.EvExhaustForegroundService {
    public <init>();
}

# Preserve enums persisted by `.name` in DataStore Preferences, passed via Intent extras,
# or matched by `enumValues<T>()` / `entries.firstOrNull { it.name == raw }`.
-keep enum com.avas.core.telemetry.ExhaustPreset { *; }
-keep enum com.avas.core.telemetry.VolumeMode { *; }
-keep enum com.avas.core.telemetry.HighSpeedTaperMode { *; }
-keep enum com.avas.core.telemetry.SpeedSourceKind { *; }
-keep enum com.avas.core.telemetry.MotionState { *; }
-keep enum com.evexhaust.android.storage.CockpitAccentPreset { *; }
-keep enum com.evexhaust.android.session.RideMode { *; }
-keep enum com.evexhaust.android.session.SessionError { *; }
-keep enum com.evexhaust.android.audio.SafetyMuteReason { *; }
-keep enum com.evexhaust.android.audio.RouteVerificationState { *; }
-keep enum com.evexhaust.android.audio.RouteBlockCause { *; }
-keep enum com.evexhaust.android.service.ServiceErrorReason { *; }

# Keep enum static lookup methods used by Kotlin reflection/enumValues calls.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    public static kotlin.enums.EnumEntries getEntries();
}
