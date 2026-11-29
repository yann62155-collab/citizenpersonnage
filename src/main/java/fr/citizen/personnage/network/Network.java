package fr.citizen.personnage.network;

import fr.citizen.personnage.CitizenPersonnage;
import fr.citizen.personnage.data.Personnage;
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
import java.util.Map;
import java.util.UUID;

/** Paquets réseau du mod. Les paquets sont optionnels : un client sans le mod (console via Geyser) peut quand même se connecter. */
public final class Network {
    private Network() {}

    /** Serveur → client : ouvre l'écran de création (erreur vide = première ouverture). */
    public record OuvrirCreation(String erreur) implements CustomPacketPayload {
        public static final Type<OuvrirCreation> TYPE = new Type<>(CitizenPersonnage.id("ouvrir_creation"));
        public static final StreamCodec<ByteBuf, OuvrirCreation> CODEC =
                ByteBufCodecs.stringUtf8(256).map(OuvrirCreation::new, OuvrirCreation::erreur);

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

    /** Client → serveur : le joueur valide son personnage. */
    public record Creer(Personnage personnage) implements CustomPacketPayload {
        public static final Type<Creer> TYPE = new Type<>(CitizenPersonnage.id("creer"));
        public static final StreamCodec<ByteBuf, Creer> CODEC =
                Personnage.STREAM_CODEC.map(Creer::new, Creer::personnage);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1").optional();
        // Les lambdas « client » ne sont exécutées que côté client : aucune classe client n'est chargée sur le serveur.
        r.playToClient(OuvrirCreation.TYPE, OuvrirCreation.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.citizen.personnage.client.ClientHooks.ouvrirCreation(p.erreur())));
        r.playToClient(Synchro.TYPE, Synchro.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.citizen.personnage.client.ClientHooks.synchro(p.personnages(), p.complet())));
        r.playToClient(Retrait.TYPE, Retrait.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.citizen.personnage.client.ClientHooks.retrait(p.joueur())));
        r.playToServer(Creer.TYPE, Creer.CODEC, Network::recevoirCreation);
    }

    private static void recevoirCreation(Creer p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) {
                ServerEvents.creerPersonnage(sp, p.personnage(), true);
            }
        });
    }
}
