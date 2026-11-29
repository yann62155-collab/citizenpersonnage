package fr.citizen.personnage.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.citizen.personnage.CitizenPersonnage;
import fr.citizen.personnage.Config;
import fr.citizen.personnage.SkinCatalog;
import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.PersonnageData;
import fr.citizen.personnage.network.Network;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Collection;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Toute la logique serveur : blocage avant création, validation, commandes, noms. */
public final class ServerEvents {
    private ServerEvents() {}

    /** Joueurs en cours de création → position où ils sont maintenus. */
    private static final Map<UUID, Ancre> EN_CREATION = new ConcurrentHashMap<>();
    private static final Random RANDOM = new Random();
    public static final String TAG_PERSISTANT = "CitizenPersonnage";

    private record Ancre(Vec3 pos, float yaw, float pitch) {}

    public static boolean enCreation(Player p) {
        return EN_CREATION.containsKey(p.getUUID());
    }

    // ------------------------------------------------------------------ connexion

    @SubscribeEvent
    public static void connexion(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        PersonnageData data = PersonnageData.get(sp.server);

        // Le joueur reçoit les apparences de tout le monde.
        envoyer(sp, new Network.Synchro(new java.util.HashMap<>(data.tous()), true));

        Personnage p = data.get(sp.getUUID());
        if (p != null) {
            ecrireTagPersistant(sp, p);
            sp.refreshDisplayName();
            sp.refreshTabListName();
            return;
        }
        demarrerCreation(sp, "");
    }

    @SubscribeEvent
    public static void deconnexion(PlayerEvent.PlayerLoggedOutEvent event) {
        EN_CREATION.remove(event.getEntity().getUUID());
    }

    private static void demarrerCreation(ServerPlayer sp, String erreur) {
        EN_CREATION.putIfAbsent(sp.getUUID(), new Ancre(sp.position(), sp.getYRot(), sp.getXRot()));
        if (aLeMod(sp)) {
            envoyer(sp, new Network.OuvrirCreation(erreur));
        } else {
            // Joueur sans le mod (console / Bedrock) : création par commande.
            if (!erreur.isEmpty()) sp.sendSystemMessage(Component.literal(erreur).withStyle(ChatFormatting.RED));
            sp.sendSystemMessage(Component.literal("⚜ Création de ton personnage ⚜").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            sp.sendSystemMessage(Component.literal("Choisis ta tête, ton corps et tes jambes (1 à " + SkinCatalog.COUNT + ") puis ton prénom et ton nom :")
                    .withStyle(ChatFormatting.YELLOW));
            sp.sendSystemMessage(Component.literal("/personnage creer <tête> <corps> <jambes> <Prénom> <Nom>").withStyle(ChatFormatting.WHITE));
            sp.sendSystemMessage(Component.literal("ou au hasard : /personnage aleatoire <Prénom> <Nom>").withStyle(ChatFormatting.WHITE));
            sp.sendSystemMessage(Component.literal("ou garder ton propre skin : /personnage monskin <Prénom> <Nom>").withStyle(ChatFormatting.WHITE));
        }
    }

    // --------------------------------------------------------- création validée

    /** Valide et enregistre un personnage. Retourne null si OK, sinon le message d'erreur. */
    public static String creerPersonnage(ServerPlayer sp, Personnage brut, boolean depuisEcran) {
        if (!enCreation(sp)) {
            return "Ton personnage est déjà créé.";
        }
        Personnage p = new Personnage(brut.tete(), brut.corps(), brut.jambes(),
                Personnage.capitaliser(brut.prenom()), Personnage.capitaliser(brut.nom()));
        PersonnageData data = PersonnageData.get(sp.server);
        String erreur = p.verifier();
        if (erreur == null && Config.NOMS_UNIQUES.get() && data.nomPris(p.prenom(), p.nom(), sp.getUUID())) {
            erreur = "Un habitant du royaume porte déjà le nom « " + p.nomComplet() + " ».";
        }
        if (erreur != null) {
            if (depuisEcran) envoyer(sp, new Network.OuvrirCreation(erreur));
            return erreur;
        }

        data.set(sp.getUUID(), p);
        EN_CREATION.remove(sp.getUUID());
        ecrireTagPersistant(sp, p);

        Network.Synchro maj = new Network.Synchro(Map.of(sp.getUUID(), p), false);
        for (ServerPlayer autre : sp.server.getPlayerList().getPlayers()) envoyer(autre, maj);
        sp.refreshDisplayName();
        sp.refreshTabListName();

        CitizenPersonnage.LOGGER.info("Personnage créé : {} → {} ({})",
                sp.getGameProfile().getName(), p.nomComplet(), p.descriptionSkin());

        envoyerAuRecensement(sp);
        sp.sendSystemMessage(Component.literal("Bienvenue dans le royaume, " + p.nomComplet() + " !").withStyle(ChatFormatting.GOLD));
        sp.sendSystemMessage(Component.literal(Config.MESSAGE_RECENSEMENT.get()).withStyle(ChatFormatting.YELLOW));
        return null;
    }

    private static void envoyerAuRecensement(ServerPlayer sp) {
        PersonnageData.PointRecensement pt = PersonnageData.get(sp.server).recensement();
        if (pt == null) return;
        ServerLevel level = sp.server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(pt.dimension())));
        if (level == null) {
            CitizenPersonnage.LOGGER.warn("Dimension du recensement introuvable : {}", pt.dimension());
            return;
        }
        sp.teleportTo(level, pt.x(), pt.y(), pt.z(), pt.yaw(), pt.pitch());
    }

    /** Données lisibles par les autres mods Citizen (ex. recensement de Citizen Economy) sans dépendance. */
    private static void ecrireTagPersistant(ServerPlayer sp, Personnage p) {
        sp.getPersistentData().put(TAG_PERSISTANT, p.toTag());
    }

    // ------------------------------------------------- blocage avant la création

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        Ancre a = EN_CREATION.get(sp.getUUID());
        if (a == null) return;
        sp.fallDistance = 0;
        if (sp.position().distanceToSqr(a.pos()) > 0.25) {
            sp.connection.teleport(a.pos().x, a.pos().y, a.pos().z, a.yaw(), a.pitch());
        }
        // Rappel régulier pour les joueurs sans le mod.
        if (sp.tickCount % 400 == 0 && !aLeMod(sp)) {
            sp.sendSystemMessage(Component.literal("Crée ton personnage : /personnage creer <tête> <corps> <jambes> <Prénom> <Nom>")
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    @SubscribeEvent
    public static void degats(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp && enCreation(sp)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void clicDroitBloc(PlayerInteractEvent.RightClickBlock e) {
        if (enCreation(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void clicDroitObjet(PlayerInteractEvent.RightClickItem e) {
        if (enCreation(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void clicGauche(PlayerInteractEvent.LeftClickBlock e) {
        if (enCreation(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void interactionEntite(PlayerInteractEvent.EntityInteract e) {
        if (enCreation(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void attaque(AttackEntityEvent e) {
        if (enCreation(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void casse(BlockEvent.BreakEvent e) {
        if (enCreation(e.getPlayer())) e.setCanceled(true);
    }

    // ------------------------------------------------------------------- noms

    // Priorité haute : un surnom donné par un admin avec Citizen Noms (priorité normale) passe après et l'emporte.
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void nom(PlayerEvent.NameFormat event) {
        if (!Config.lire(Config.NOM_AU_DESSUS_DE_LA_TETE, true)) return;
        Personnage p = trouver(event.getEntity());
        if (p != null) event.setDisplayname(Component.literal(p.nomComplet()));
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void nomTab(PlayerEvent.TabListNameFormat event) {
        if (!Config.lire(Config.NOM_DANS_TAB, false)) return;
        Personnage p = trouver(event.getEntity());
        if (p != null) event.setDisplayName(Component.literal(p.nomComplet()));
    }

    private static Personnage trouver(Player player) {
        if (player.level().isClientSide) {
            return fr.citizen.personnage.client.ClientCache.get(player.getUUID());
        }
        MinecraftServer server = player.getServer();
        return server == null ? null : PersonnageData.get(server).get(player.getUUID());
    }

    // ------------------------------------------------------------- commandes

    @SubscribeEvent
    public static void commandes(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();

        d.register(Commands.literal("personnage")
                .executes(ServerEvents::cmdPersonnage)
                .then(Commands.literal("creer")
                        .then(Commands.argument("tete", IntegerArgumentType.integer(1, SkinCatalog.COUNT))
                                .then(Commands.argument("corps", IntegerArgumentType.integer(1, SkinCatalog.COUNT))
                                        .then(Commands.argument("jambes", IntegerArgumentType.integer(1, SkinCatalog.COUNT))
                                                .then(Commands.argument("prenom_nom", StringArgumentType.greedyString())
                                                        .executes(c -> cmdCreer(c,
                                                                IntegerArgumentType.getInteger(c, "tete") - 1,
                                                                IntegerArgumentType.getInteger(c, "corps") - 1,
                                                                IntegerArgumentType.getInteger(c, "jambes") - 1)))))))
                .then(Commands.literal("monskin")
                        .then(Commands.argument("prenom_nom", StringArgumentType.greedyString())
                                .executes(c -> cmdCreer(c, Personnage.MON_SKIN, Personnage.MON_SKIN, Personnage.MON_SKIN))))
                .then(Commands.literal("aleatoire")
                        .then(Commands.argument("prenom_nom", StringArgumentType.greedyString())
                                .executes(c -> cmdCreer(c,
                                        RANDOM.nextInt(SkinCatalog.COUNT),
                                        RANDOM.nextInt(SkinCatalog.COUNT),
                                        RANDOM.nextInt(SkinCatalog.COUNT))))));

        d.register(Commands.literal("cperso")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("reset")
                        .then(Commands.argument("joueurs", EntityArgument.players())
                                .executes(c -> cmdReset(c, EntityArgument.getPlayers(c, "joueurs")))))
                .then(Commands.literal("info")
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .executes(c -> cmdInfo(c, EntityArgument.getPlayer(c, "joueur")))))
                .then(Commands.literal("recensement")
                        .then(Commands.literal("definir").executes(ServerEvents::cmdDefinirRecensement))
                        .then(Commands.literal("retirer").executes(c -> {
                            PersonnageData.get(c.getSource().getServer()).setRecensement(null);
                            c.getSource().sendSuccess(() -> Component.literal("Point du recensement retiré : les nouveaux personnages restent au spawn."), true);
                            return 1;
                        })))
                .then(Commands.literal("stats").executes(c -> {
                    int n = PersonnageData.get(c.getSource().getServer()).tous().size();
                    c.getSource().sendSuccess(() -> Component.literal(n + " personnage(s) créé(s), " + EN_CREATION.size()
                            + " joueur(s) en création, " + SkinCatalog.COUNT + " skins disponibles."), false);
                    return n;
                })));
    }

    private static int cmdPersonnage(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer sp = c.getSource().getPlayerOrException();
        if (enCreation(sp)) {
            demarrerCreation(sp, "");
            return 1;
        }
        Personnage p = PersonnageData.get(sp.server).get(sp.getUUID());
        if (p != null) {
            sp.sendSystemMessage(Component.literal("Ton personnage : " + p.nomComplet() + " (" + p.descriptionSkin() + ")")
                    .withStyle(ChatFormatting.GOLD));
        }
        return 1;
    }

    private static int cmdCreer(CommandContext<CommandSourceStack> c, int tete, int corps, int jambes) throws CommandSyntaxException {
        ServerPlayer sp = c.getSource().getPlayerOrException();
        String saisie = StringArgumentType.getString(c, "prenom_nom").trim();
        int espace = saisie.indexOf(' ');
        if (espace < 0) {
            c.getSource().sendFailure(Component.literal("Indique ton prénom ET ton nom, par exemple : Aldric Delaforge"));
            return 0;
        }
        String prenom = saisie.substring(0, espace).trim();
        String nom = saisie.substring(espace + 1).trim();
        String erreur = creerPersonnage(sp, new Personnage(tete, corps, jambes, prenom, nom), false);
        if (erreur != null) {
            c.getSource().sendFailure(Component.literal(erreur));
            return 0;
        }
        return 1;
    }

    private static int cmdReset(CommandContext<CommandSourceStack> c, Collection<ServerPlayer> joueurs) {
        PersonnageData data = PersonnageData.get(c.getSource().getServer());
        for (ServerPlayer sp : joueurs) {
            data.remove(sp.getUUID());
            sp.getPersistentData().remove(TAG_PERSISTANT);
            Network.Retrait retrait = new Network.Retrait(sp.getUUID());
            for (ServerPlayer autre : sp.server.getPlayerList().getPlayers()) envoyer(autre, retrait);
            sp.refreshDisplayName();
            sp.refreshTabListName();
            demarrerCreation(sp, "");
        }
        c.getSource().sendSuccess(() -> Component.literal(joueurs.size() + " joueur(s) renvoyé(s) à la création de personnage."), true);
        return joueurs.size();
    }

    private static int cmdInfo(CommandContext<CommandSourceStack> c, ServerPlayer cible) {
        Personnage p = PersonnageData.get(c.getSource().getServer()).get(cible.getUUID());
        String pseudo = cible.getGameProfile().getName();
        if (p == null) {
            c.getSource().sendSuccess(() -> Component.literal(pseudo + " n'a pas encore de personnage."), false);
            return 0;
        }
        MutableComponent msg = Component.literal(pseudo + " → " + p.nomComplet() + " | " + p.descriptionSkin() + " ")
                .append(Component.literal("[reset]").withStyle(Style.EMPTY.withColor(ChatFormatting.RED)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/cperso reset " + pseudo))));
        c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    private static int cmdDefinirRecensement(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer sp = c.getSource().getPlayerOrException();
        PersonnageData.get(sp.server).setRecensement(new PersonnageData.PointRecensement(
                sp.level().dimension().location().toString(), sp.getX(), sp.getY(), sp.getZ(), sp.getYRot(), sp.getXRot()));
        c.getSource().sendSuccess(() -> Component.literal("Bureau du recensement défini ici : les nouveaux personnages y seront envoyés."), true);
        return 1;
    }

    // ----------------------------------------------------------------- outils

    public static boolean aLeMod(ServerPlayer sp) {
        return sp.connection.hasChannel(Network.OuvrirCreation.TYPE);
    }

    private static void envoyer(ServerPlayer sp, CustomPacketPayload payload) {
        if (aLeMod(sp)) PacketDistributor.sendToPlayer(sp, payload);
    }
}
