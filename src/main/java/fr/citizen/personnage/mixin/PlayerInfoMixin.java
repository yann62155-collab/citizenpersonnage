package fr.citizen.personnage.mixin;

import com.mojang.authlib.GameProfile;
import fr.citizen.personnage.client.ClientHooks;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Remplace le skin d'un joueur (rendu du joueur, tête dans la liste Tab…)
 * par le skin assemblé de son personnage.
 */
@Mixin(PlayerInfo.class)
public abstract class PlayerInfoMixin {
    @Shadow
    public abstract GameProfile getProfile();

    @Inject(method = "getSkin", at = @At("HEAD"), cancellable = true)
    private void citizenpersonnage$skin(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin skin = ClientHooks.skinPour(getProfile().getId());
        if (skin != null) cir.setReturnValue(skin);
    }
}
