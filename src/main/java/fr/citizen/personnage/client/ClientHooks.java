package fr.citizen.personnage.client;

import fr.citizen.personnage.CitizenPersonnage;
import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.SkinData;
import fr.citizen.personnage.network.Network;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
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
import java.util.function.Supplier;

/** Réception des paquets et événements côté client. */
@EventBusSubscriber(modid = CitizenPersonnage.MODID, value = Dist.CLIENT)
public final class ClientHooks {
    private ClientHooks() {}

    /** Écran demandé par le serveur, ouvert dès que le monde est chargé. */
    @Nullable private static Supplier<Screen> ecranEnAttente;
    /** Vrai : le serveur nous bloque tant que l'écran n'est pas validé (il est rouvert s'il se ferme). */
    private static boolean obligatoire;

    // ---------------------------------------------------------------- paquets

    public static void ouvrirCreation(String erreur, boolean annulable) {
        String e = erreur == null ? "" : erreur;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PersonnageScreen ecran) {
            ecran.afficherErreur(e);
            return;
        }
        demander(() -> new PersonnageScreen(e, annulable), !annulable);
    }

    /** Écran de modification du skin du personnage joué (/personnage skin). */
    public static void ouvrirModification(Network.OuvrirModification p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PersonnageScreen ecran && ecran.modification()) {
            ecran.afficherErreur(p.erreur());
            return;
        }
        if (mc.screen instanceof SkinPersoScreen) return;
        demander(() -> new PersonnageScreen(p.personnage(), p.skin(), p.erreur()), false);
    }

    public static void skinJoueur(UUID joueur, SkinData skin) {
        if (skin == null || skin.vide()) {
            ClientCache.SKINS.remove(joueur);
            SkinComposer.oublierPerso(joueur);
        } else {
            ClientCache.SKINS.put(joueur, skin);
        }
    }

    public static void ouvrirChoix(Network.OuvrirChoix p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ChoixScreen ecran) {
            ecran.mettreAJour(p);
            return;
        }
        demander(() -> new ChoixScreen(p), p.obligatoire());
    }

    private static void demander(Supplier<Screen> ecran, boolean estObligatoire) {
        ecranEnAttente = ecran;
        obligatoire = estObligatoire;
        Minecraft mc = Minecraft.getInstance();
        // Monde déjà chargé : on ouvre tout de suite (sinon au prochain tick, après l'écran de chargement).
        if (mc.player != null && mc.level != null && !(mc.screen instanceof ReceivingLevelScreen)) {
            mc.setScreen(ecran.get());
            if (!obligatoire) ecranEnAttente = null;
        }
    }

    /** Le joueur a quitté volontairement un écran non obligatoire. */
    static void ecranFerme() {
        if (!obligatoire) ecranEnAttente = null;
        ClientCache.apercu = null;
        ClientCache.apercuSkin = SkinData.AUCUN;
    }

    public static void synchro(Map<UUID, Personnage> personnages, boolean complet) {
        if (complet) ClientCache.PERSONNAGES.clear();
        ClientCache.PERSONNAGES.putAll(personnages);
        Minecraft mc = Minecraft.getInstance();
        // Notre personnage vient d'être créé ou choisi : on ferme l'écran.
        if (!complet && mc.player != null && personnages.containsKey(mc.player.getUUID())) {
            ecranEnAttente = null;
            obligatoire = false;
            ClientCache.apercu = null;
            if (mc.screen instanceof PersonnageScreen || mc.screen instanceof ChoixScreen) mc.setScreen(null);
        }
        rafraichirNoms();
    }

    public static void retrait(UUID joueur) {
        ClientCache.PERSONNAGES.remove(joueur);
        skinJoueur(joueur, SkinData.AUCUN);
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
            if (apercu.monSkin()) return null;
            if (apercu.perso()) return SkinComposer.apercuPerso(ClientCache.apercuSkin);
            return SkinComposer.apercu(apercu);
        }
        Personnage p = ClientCache.PERSONNAGES.get(uuid);
        // null = skin d'origine du compte Minecraft (pas de personnage, ou choix « mon propre skin »)
        if (p == null || p.monSkin()) return null;
        if (p.perso()) return SkinComposer.perso(uuid, ClientCache.SKINS.get(uuid));
        return SkinComposer.skin(p);
    }

    // -------------------------------------------------------------- événements

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (ecranEnAttente == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (mc.screen == null) {
            mc.setScreen(ecranEnAttente.get());
            if (!obligatoire) ecranEnAttente = null;
        }
    }

    @SubscribeEvent
    public static void deconnexion(ClientPlayerNetworkEvent.LoggingOut event) {
        ecranEnAttente = null;
        obligatoire = false;
        ClientCache.PERSONNAGES.clear();
        ClientCache.SKINS.clear();
        ClientCache.apercu = null;
        ClientCache.apercuSkin = SkinData.AUCUN;
        SkinComposer.vider();
    }
}
