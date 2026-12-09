# Consumer ProGuard rules for AmbientLight library
# Keep XML inflation constructors and SavedState CREATOR while allowing R8 to tree-shake unused Compose/UI code.
-keepclassmembers class com.lapcevichme.ambientlight.ambient.AmbientBackdropView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
-keepclassmembers class com.lapcevichme.ambientlight.ambient.AmbientBackdropView$SavedState {
    public static final android.os.Parcelable$Creator CREATOR;
}
-keepclassmembers class com.lapcevichme.ambientlight.ambient.AmbientConfig {
    public static final android.os.Parcelable$Creator CREATOR;
}
-keepclassmembers class com.lapcevichme.ambientlight.player.InterceptingTextureView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
