# 保留 JNI 方法名，Rust 侧按名字查找
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.dsh.transcoder.core.NativeCodec { *; }
