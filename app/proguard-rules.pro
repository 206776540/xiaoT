# ============================================================
#  小T记账 · R8 混淆与压缩规则
#  需求 2：release 版开启 R8，体积更小、启动更快
# ============================================================

# ---------- 清单里引用的类（AGP 通常会自动保留，这里再保险一次）----------
-keep class com.xiaot.jizhang.XiaoTApp { *; }
-keep class com.xiaot.jizhang.MainActivity { *; }
-keep class com.xiaot.jizhang.util.BudgetReminderReceiver { *; }

# ---------- Room ----------
# Room 生成的实现类是通过反射装载的，必须保留
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# 实体类不混淆（字段名要跟数据库列名对上，保守起见整个 data 包都保留）
-keep class com.xiaot.jizhang.data.** { *; }

# ---------- Kotlin / 协程 ----------
-dontwarn kotlinx.coroutines.**
-dontwarn kotlin.**

# ---------- Compose ----------
-dontwarn androidx.compose.**

# ---------- 离线语音识别（Vosk + JNA）----------
# 它们通过 JNI 调用 libvosk.so / libjnidispatch.so，本地代码会按名字回头找 Java 类和方法；
# R8 如果改名或删掉「看起来没人用」的成员，真机上就会报找不到方法。所以整包保留、不混淆。
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }
-keepclassmembers class * implements com.sun.jna.Library { *; }
-dontwarn java.awt.**
-dontwarn javax.swing.**

# ---------- 保留行号，崩溃时能定位到源码行 ----------
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------- 保留注解信息 ----------
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
