# Keep JNI entry points and Kotlin external declarations
-keep class dev.rusttube.core.NativeCore { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
