# Consumer ProGuard rules for AmbientLight Core
# Keep XML inflation constructors and Parcelable CREATORs while allowing R8 to tree-shake unused code.
-keepclassmembers class io.github.lapcevichme.ambientlight.AmbientBackdropView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
-keepclassmembers class io.github.lapcevichme.ambientlight.AmbientBackdropView$SavedState {
    public static final android.os.Parcelable$Creator CREATOR;
}
-keepclassmembers class io.github.lapcevichme.ambientlight.AmbientConfig {
    public static final android.os.Parcelable$Creator CREATOR;
}
-keepclassmembers class io.github.lapcevichme.ambientlight.InterceptingTextureView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
