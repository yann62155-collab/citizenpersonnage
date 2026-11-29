package fr.citizen.personnage.client;

import fr.citizen.personnage.CitizenPersonnage;
import fr.citizen.personnage.data.Personnage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;

/** Réception des paquets et événements côté client. */
@EventBusSubscriber(modid = CitizenPersonnage.MODID, value = Dist.CLIENT)
public final class ClientHooks {
    private ClientHooks() {}

    /** Vrai tant que le serveur attend notre personnage. */
    private static boolean creationEnAttente;
    private static String derniereErreur = "";

    // ---------------------------------------------------------------- paquets

    public static void ouvrirCreation(String erreur) {
        creationEnAttente = true;
        derniereErreur = erreur == null ? "" : erreur;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PersonnageScreen ecran) {
            ecran.afficherErreur(derniereErreur);
        }
        // Sinon l'écran s'ouvre au prochain tick, une fois le monde chargé.
    }

    public static void synchro(Map<UUID, Personnage> personnages, boolean complet) {
        if (complet) ClientCache.PERSONNAGES.clear();
        ClientCache.PERSONNAGES.putAll(personnages);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && personnages.containsKey(mc.player.getUUID())) {
            creationEnAttente = false;
            ClientCache.apercu = null;
            if (mc.screen instanceof PersonnageScreen) mc.setScreen(null);
        }
        rafraichirNoms();
    }

    public static void retrait(UUID joueur) {
        ClientCache.PERSONNAGES.remove(joueur);
        rafraichirNoms();
    }

    private static void rafraichirNoms() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        for (Player p : mc.level.players()) p.refreshDisplayName();
    }

    // ------------------------------------------------------------------ skins

    /** Appelé par le mixin de PlayerInfo : remplace le skin si le joueur a un personnage. */
    @Nullable
    public static PlayerSkin skinPour(UUID uuid) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread()) return null;
        Personnage apercu = ClientCache.apercu;
        if (apercu != null && mc.player != null && uuid.equals(mc.player.getUUID())) {
            return apercu.monSkin() ? null : SkinComposer.apercu(apercu);
        }
        Personnage p = ClientCache.PERSONNAGES.get(uuid);
        // null = skin d'origine du compte Minecraft (pas de personnage, ou choix « mon propre skin »)
        return p == null || p.monSkin() ? null : SkinComposer.skin(p);
    }

    // -------------------------------------------------------------- événements

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!creationEnAttente) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (mc.screen == null) {
            mc.setScreen(new PersonnageScreen(derniereErreur));
            derniereErreur = "";
        }
    }

    @SubscribeEvent
    public static void deconnexion(ClientPlayerNetworkEvent.LoggingOut event) {
        creationEnAttente = false;
        derniereErreur = "";
        ClientCache.PERSONNAGES.clear();
        ClientCache.apercu = null;
        SkinComposer.vider();
    }
}
