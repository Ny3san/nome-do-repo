package local.mixin;
import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(Window.class)
abstract class WindowMixin {
    @Inject(method="updateDisplay", at=@At("HEAD"))
    private void beforeSwap(CallbackInfo ci) { local.Bridge.draw(); }
}
