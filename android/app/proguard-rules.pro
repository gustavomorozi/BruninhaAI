# Nada próprio: OkHttp, Compose e coroutines trazem as suas regras.
# O Vosk chama o código nativo pelo nome, por meio do JNA.
-dontwarn java.awt.**
-keep class com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
