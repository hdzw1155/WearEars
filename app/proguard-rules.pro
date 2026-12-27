# Keep the application, generated resources and all driver implementations intact.
# Only unreachable vendor code may be removed. aapt2 adds manifest and XML entry points.
-dontobfuscate
-dontoptimize
-keepattributes *
# Includes the AppWidgetProvider instantiated by the launcher and its RemoteViews callbacks.
-keep class com.hdz.wearcontrol.** { *; }
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }

# Framework Binder/Parcel and Tiles callbacks, including request and response types.
-keepclassmembers class * implements android.os.Parcelable { public static ** CREATOR; }
-keep interface com.google.common.util.concurrent.ListenableFuture { *; }
-keep class androidx.wear.tiles.*Data
-keep class androidx.wear.tiles.EventBuilders$*Event
-keep class androidx.wear.tiles.TileService { public *; protected *; }
-keep class androidx.wear.tiles.RequestBuilders$*Request
-keep class androidx.wear.tiles.TileBuilders$Tile
-keep class androidx.wear.tiles.ResourceBuilders$Resources
-keep class androidx.wear.tiles.LayoutElementBuilders$Layout
-keep class androidx.wear.tiles.TimelineBuilders$Timeline

# tiles-proto 1.1.0 embeds a relocated protobuf-lite runtime. MessageSchema
# resolves the fields named in dynamicMethod's raw message info reflectively.
-keep class androidx.wear.tiles.protobuf.MessageSchema
-keep class androidx.wear.tiles.protobuf.Protobuf
-keep class androidx.wear.tiles.protobuf.UnsafeUtil
-keep class androidx.wear.tiles.protobuf.GeneratedMessageLite$Builder
-keep enum androidx.wear.tiles.protobuf.GeneratedMessageLite$MethodToInvoke { *; }
-keep class androidx.wear.tiles.protobuf.GeneratedMessageLite { <fields>; protected *** dynamicMethod(...); }
-keep class androidx.wear.tiles.proto.** extends androidx.wear.tiles.protobuf.GeneratedMessageLite {
    <fields>;
    protected *** dynamicMethod(...);
    public static *** newBuilder(...);
    public static *** getDefaultInstance();
}
