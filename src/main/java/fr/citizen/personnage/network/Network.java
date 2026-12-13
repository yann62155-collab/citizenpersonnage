package fr.citizen.personnage.network;

import fr.citizen.personnage.CitizenPersonnage;
import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.SkinData;
import fr.citizen.personnage.server.ServerEvents;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Paquets réseau du mod. Les paquets sont optionnels : un client sans le mod (console via Geyser) peut quand même se connecter. */
public final class Network {
    private Network() {}

    /**
     * Serveur → client : ouvre l'écran de création (erreur vide = première ouverture).
     * annulable = personnage supplémentaire (le joueur peut fermer l'écran).
     */
    public record OuvrirCreation(String erreur, boolean annulable) implements CustomPacketPayload {
        public static final Type<OuvrirCreation> TYPE = new Type<>(CitizenPersonnage.id("ouvrir_creation"));
        public static final StreamCodec<ByteBuf, OuvrirCreation> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), OuvrirCreation::erreur,
                ByteBufCodecs.BOOL, OuvrirCreation::annulable,
                OuvrirCreation::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : personnages connus (complet = remplace tout le cache). */
    public record Synchro(Map<UUID, Personnage> personnages, boolean complet) implements CustomPacketPayload {
        public static final Type<Synchro> TYPE = new Type<>(CitizenPersonnage.id("synchro"));
        public static final StreamCodec<ByteBuf, Synchro> CODEC = StreamCodec.composite(
                ByteBufCodecs.<ByteBuf, UUID, Personnage, Map<UUID, Personnage>>map(
                        HashMap::new, UUIDUtil.STREAM_CODEC, Personnage.STREAM_CODEC), Synchro::personnages,
                ByteBufCodecs.BOOL, Synchro::complet,
                Synchro::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : un personnage a été supprimé (reset admin). */
    public record Retrait(UUID joueur) implements CustomPacketPayload {
        public static final Type<Retrait> TYPE = new Type<>(CitizenPersonnage.id("retrait"));
        public static final StreamCodec<ByteBuf, Retrait> CODEC =
                UUIDUtil.STREAM_CODEC.map(Retrait::new, Retrait::joueur);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Serveur → client : ouvre l'écran de choix du personnage (joueurs avec plusieurs personnages).
     * obligatoire = à la connexion, l'écran ne peut pas être fermé sans choisir.
     */
    public record OuvrirChoix(List<Personnage> liste, List<SkinData> skins, int actif, int max, boolean obligatoire, String message)
            implements CustomPacketPayload {
        public static final Type<OuvrirChoix> TYPE = new Type<>(CitizenPersonnage.id("ouvrir_choix"));
        public static final StreamCodec<ByteBuf, OuvrirChoix> CODEC = StreamCodec.composite(
                Personnage.STREAM_CODEC.apply(ByteBufCodecs.list(32)), OuvrirChoix::liste,
                SkinData.STREAM_CODEC.apply(ByteBufCodecs.list(32)), OuvrirChoix::skins,
                ByteBufCodecs.VAR_INT, OuvrirChoix::actif,
                ByteBufCodecs.VAR_INT, OuvrirChoix::max,
                ByteBufCodecs.BOOL, OuvrirChoix::obligatoire,
                ByteBufCodecs.stringUtf8(256), OuvrirChoix::message,
                OuvrirChoix::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : action dans l'écran de choix. */
    public record ActionChoix(int action, int index) implements CustomPacketPayload {
        public static final int JOUER = 0;
        public static final int NOUVEAU = 1;
        public static final int SUPPRIMER = 2;
        public static final int FERMER = 3;
        public static final Type<ActionChoix> TYPE = new Type<>(CitizenPersonnage.id("action_choix"));
        public static final StreamCodec<ByteBuf, ActionChoix> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ActionChoix::action,
                ByteBufCodecs.VAR_INT, ActionChoix::index,
                ActionChoix::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : le joueur ferme l'écran de création d'un personnage supplémentaire. */
    public record AnnulerCreation() implements CustomPacketPayload {
        public static final AnnulerCreation INSTANCE = new AnnulerCreation();
        public static final Type<AnnulerCreation> TYPE = new Type<>(CitizenPersonnage.id("annuler_creation"));
        public static final StreamCodec<ByteBuf, AnnulerCreation> CODEC = StreamCodec.unit(INSTANCE);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : le joueur valide son personnage (skin = son skin personnalisé, s'il en a choisi un). */
    public record Creer(Personnage personnage, SkinData skin) implements CustomPacketPayload {
        public static final Type<Creer> TYPE = new Type<>(CitizenPersonnage.id("creer"));
        public static final StreamCodec<ByteBuf, Creer> CODEC = StreamCodec.composite(
                Personnage.STREAM_CODEC, Creer::personnage,
                SkinData.STREAM_CODEC, Creer::skin,
                Creer::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : skin personnalisé d'un joueur (vide = il n'en a plus). */
    public record SkinJoueur(UUID joueur, SkinData skin) implements CustomPacketPayload {
        public static final Type<SkinJoueur> TYPE = new Type<>(CitizenPersonnage.id("skin_joueur"));
        public static final StreamCodec<ByteBuf, SkinJoueur> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, SkinJoueur::joueur,
                SkinData.STREAM_CODEC, SkinJoueur::skin,
                SkinJoueur::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : ouvre l'écran de modification du skin du personnage joué. */
    public record OuvrirModification(Personnage personnage, SkinData skin, String erreur) implements CustomPacketPayload {
        public static final Type<OuvrirModification> TYPE = new Type<>(CitizenPersonnage.id("ouvrir_modification"));
        public static final StreamCodec<ByteBuf, OuvrirModification> CODEC = StreamCodec.composite(
                Personnage.STREAM_CODEC, OuvrirModification::personnage,
                SkinData.STREAM_CODEC, OuvrirModification::skin,
                ByteBufCodecs.stringUtf8(256), OuvrirModification::erreur,
                OuvrirModification::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : nouvelle apparence du personnage joué (seuls tête/corps/jambes comptent). */
    public record Modifier(Personnage personnage, SkinData skin) implements CustomPacketPayload {
        public static final Type<Modifier> TYPE = new Type<>(CitizenPersonnage.id("modifier"));
        public static final StreamCodec<ByteBuf, Modifier> CODEC = StreamCodec.composite(
                Personnage.STREAM_CODEC, Modifier::personnage,
                SkinData.STREAM_CODEC, Modifier::skin,
                Modifier::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("2").optional();
        // Les lambdas « client » ne sont exécutées que côté client : aucune classe client n'est chargée sur le serveur.
        r.playToClient(OuvrirCreation.TYPE, OuvrirCreation.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.citizen.personnage.client.ClientHooks.ouvrirCreation(p.erreur(), p.annulable())));
        r.playToClient(OuvrirChoix.TYPE, OuvrirChoix.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.citizen.personnage.client.ClientHooks.ouvrirChoix(p)));
        r.playToClient(Synchro.TYPE, Synchro.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.citizen.personnage.client.ClientHooks.synchro(p.personnages(), p.complet())));
        r.playToClient(Retrait.TYPE, Retrait.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.citizen.personnage.client.ClientHooks.retrait(p.joueur())));
        r.playToClient(SkinJoueur.TYPE, SkinJoueur.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.citizen.personnage.client.ClientHooks.skinJoueur(p.joueur(), p.skin())));
        r.playToClient(OuvrirModification.TYPE, OuvrirModification.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.citizen.personnage.client.ClientHooks.ouvrirModification(p)));
        r.playToServer(Modifier.TYPE, Modifier.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) ServerEvents.modifierSkin(sp, p.personnage(), p.skin(), true);
        }));
        r.playToServer(Creer.TYPE, Creer.CODEC, Network::recevoirCreation);
        r.playToServer(ActionChoix.TYPE, ActionChoix.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) ServerEvents.actionChoix(sp, p.action(), p.index(), true);
        }));
        r.playToServer(AnnulerCreation.TYPE, AnnulerCreation.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) ServerEvents.annulerCreation(sp);
        }));
    }

    private static void recevoirCreation(Creer p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) {
                ServerEvents.creerPersonnage(sp, p.personnage(), p.skin(), true);
            }
        });
    }
}
