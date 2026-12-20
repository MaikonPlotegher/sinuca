# Preservar apenas os métodos JNI chamados pelo motor C++ nativo
-keep class com.sinucaarena.mobile.engine.NativeBridge {
    native <methods>;
}

# OkHttp / Kotlin metadata necessários em runtime
-dontwarn okhttp3.**
-dontwarn okio.**

# Remover logs de debug no APK Release
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}
