# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# play-services-code-scanner pulls in firebase-components:16.1.0, whose consumer rule
# (`-keep class * implements com.google.firebase.components.ComponentRegistrar`) omits
# `<init>()`. Under R8 full mode, R8 strips CommonComponentRegistrar's default constructor,
# so MlKitContext never registers SharedPrefManager and GmsBarcodeScanning.getClient()
# crashes with a NullPointerException in release builds.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}