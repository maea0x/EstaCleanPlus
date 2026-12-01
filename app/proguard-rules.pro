# EstaClean+ release rules.
# Kotlin/Compose coroutine metadata keeps working with defaults; we only keep
# what reflection/native channels need.

# Flutter add-to-app: keep the embedding and plugin classes reachable from Java reflection.
-keep class io.flutter.embedding.** { *; }
-keep class io.flutter.plugin.** { *; }

# Shizuku provider & IPC.
-keep class rikka.shizuku.** { *; }

# org.json is part of the Android platform; no rules needed.
