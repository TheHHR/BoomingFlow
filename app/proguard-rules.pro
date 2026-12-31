# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in /Users/hemanths/Library/Android/sdk/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.kts.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Add any project specific keep options here:

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Preserve the line number information for
# debugging stack traces.
-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

-dontwarn java.lang.invoke.*
-dontwarn **$$Lambda$*
-dontwarn javax.annotation.**
-dontwarn org.commonmark.ext.gfm.strikethrough.**

-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# With R8 full mode generic signatures are stripped for classes that are not
# kept. Suspend functions are wrapped in continuations where the type argument
# is used.
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

-keep class * extends coil3.util.DecoderServiceLoaderTarget { *; }
-keep class * extends coil3.util.FetcherServiceLoaderTarget { *; }

# OkHttp
-keepattributes Signature
-keepattributes *Annotation*
-keep interface com.squareup.okhttp3.** { *; }
-dontwarn com.squareup.okhttp3.**

# Ktor (workaround for AGP 8.8.0)
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.slf4j.impl.StaticLoggerBinder

#-dontwarn
#-ignorewarnings

#Jaudiotagger
-dontwarn org.jaudiotagger.**
-dontwarn org.jcodec.**
-keep class org.jaudiotagger.** { *; }
-keep class org.jcodec.** { *; }

-keepclassmembers enum * { *; }
-keepattributes *Annotation*, Signature, Exception
-keepnames class androidx.navigation.fragment.NavHostFragment
-keep class * extends androidx.fragment.app.Fragment{}
-keepnames class * extends android.os.Parcelable
-keepnames class * extends java.io.Serializable
-keep class com.google.android.material.bottomsheet.** { *; }
-keep class com.google.android.material.transition.** { *; }

-keep class com.mardous.booming.ui.component.base.** { *; }
-keep class com.mardous.booming.ui.screen.player.styles.** { *; }

-keep class com.mardous.booming.core.model.** { *; }
-keep class com.mardous.booming.data.local.room.LyricsEntity { *; }
-keep class com.mardous.booming.data.local.backup.** { *; }
-keep class com.mardous.booming.data.remote.lastfm.model.** { *; }
-keep class com.mardous.booming.data.remote.listenbrainz.model.** { *; }
-keep class com.mardous.booming.data.remote.lyrics.model.** { *; }
-keep class com.mardous.booming.data.local.search.** { *; }
-keep class com.mardous.booming.data.model.search.** { *; }
-keep class com.mardous.booming.data.model.replaygain.** { *; }

# BoomingFlow streaming (ported code, R8 first pass)
-keep class com.mardous.booming.online.data.innertube.** { *; }
-keep class com.mardous.booming.online.data.spotify.** { *; }
-keep class com.mardous.booming.online.data.sourcepool.** { *; }
-keep class com.mardous.booming.online.model.** { *; }
-keep class com.mardous.booming.online.domain.** { *; }
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class * extends org.mozilla.javascript.VMBridge { *; }
-keep class com.google.gson.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }

# Desktop-only APIs referenced by Rhino's optimizer/script paths (never executed
# on Android; VMBridge shim bypasses them) and jsoup's optional re2j enhancer
-dontwarn jdk.dynalink.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn com.google.re2j.**

# Hide an annoying compilation warning
# http://stackoverflow.com/questions/3308010/what-is-the-ignoring-innerclasses-attribute-warning-output-during-compilation
-keepattributes EnclosingMethod

# Prevent R8 from merging widget classes and mixing their IDs.
-keepnames class com.mardous.booming.core.appwidgets.widget.**

# Release builds drop debug/verbose logging (stream URLs, drag traces, request details).
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}

# AlbumCoverViewPager sets how its covers slide.
-keepclassmembers class androidx.viewpager.widget.ViewPager { android.widget.Scroller mScroller; }
