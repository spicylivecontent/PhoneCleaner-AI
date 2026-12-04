# The Shizuku user service is started by class name in a separate process.
-keep class com.phonecleaner.ai.shizuku.** { *; }
-keep class com.phonecleaner.ai.IShellService { *; }
-keep class com.phonecleaner.ai.IShellService$* { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Built-in ADB client: TLS provider and pairing are looked up by reflection.
-keep class org.conscrypt.** { *; }
-keep class io.github.muntashirakon.** { *; }
-dontwarn javax.naming.**
-dontwarn com.android.org.conscrypt.**
-dontwarn org.apache.harmony.xnet.provider.jsse.**
