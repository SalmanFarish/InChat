# Keep line numbers for deobfuscation with mapping.txt
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations
-renamesourcefileattribute SourceFile

# Firebase Realtime Database deserializes models via reflection (getValue(Class))
-keep class com.example.inchat.data.model.** { *; }
-keepclassmembers class com.example.inchat.data.model.** { *; }

# Keep native JNI methods and classes accessed from Rust (libinchat_crypto_core.so)
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.example.inchat.crypto.NativeCryptoBridge { *; }
-keep class com.example.inchat.crypto.CryptoStateStore { *; }

# WebRTC native JNI bindings
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
-keep class io.getstream.webrtc.** { *; }
