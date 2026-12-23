# Keep JNI bridge entry points
-keepclasseswithmembernames class com.neuvoice.tts.engine.NeuTtsNative {
    native <methods>;
}
-keep class com.neuvoice.tts.engine.NeuTtsNative$AudioStreamCallback { *; }
