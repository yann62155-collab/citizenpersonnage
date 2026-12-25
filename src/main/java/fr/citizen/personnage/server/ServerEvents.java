package fr.citizen.personnage.server;

import com.mojang.authlib.GameProfile;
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
import fr.citizen.personnage.data.SkinData;
import fr.citizen.personnage.network.Network;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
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

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Toute la logique serveur : blocage avant création, validation, commandes, noms. */
public final class ServerEvents {
    private ServerEvents() {}

    /** Joueurs bloqués (création ou choix du personnage) → position où ils sont maintenus. */
    private static final Map<UUID, Ancre> BLOQUES = new ConcurrentHashMap<>();
    private static final Random RANDOM = new Random();
    /** Demandes de changement de skin envoyées par un admin : joueur → fin de validité (ms). */
    private static final Map<UUID, Long> DEMANDES_SKIN = new ConcurrentHashMap<>();
    private static final long DUREE_DEMANDE_MS = 15 * 60 * 1000L;
    public static final String TAG_PERSISTANT = "CitizenPersonnage";

    private enum Mode { CREATION_OBLIGATOIRE, CREATION_SUPPLEMENTAIRE, CHOIX }

    private record Ancre(Vec3 pos, float yaw, float pitch, Mode mode) {}

    /** Vrai tant que le joueur crée ou choisit son personnage (il ne peut pas jouer). */
    public static boolean enCreation(Player p) {
        return BLOQUES.containsKey(p.getUUID());
    }

    private static void bloquer(ServerPlayer sp, Mode mode) {
        Ancre a = BLOQUES.get(sp.getUUID());
        Vec3 pos = a != null ? a.pos() : sp.position();
        float yaw = a != null ? a.yaw() : sp.getYRot();
        float pitch = a != null ? a.pitch() : sp.getXRot();
        BLOQUES.put(sp.getUUID(), new Ancre(pos, yaw, pitch, mode));
    }

    @Nullable
    private static Mode mode(ServerPlayer sp) {
        Ancre a = BLOQUES.get(sp.getUUID());
        return a == null ? null : a.mode();
    }

    /** Nombre maximum de personnages du joueur : autorisation admin, sinon staff, sinon 1. */
    public static int maxPersonnages(ServerPlayer sp) {
        int autorise = PersonnageData.get(sp.server).maxAutorise(sp.getUUID());
        int max = 1;
        if (autorise > 0) max = autorise;
        if (sp.hasPermissions(2)) max = Math.max(max, Config.MAX_STAFF.get());
        return max;
    }

    // ------------------------------------------------------------------ connexion

    @SubscribeEvent
    public static void connexion(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        PersonnageData data = PersonnageData.get(sp.server);

        // Le joueur reçoit les apparences de tout le monde.
        envoyer(sp, new Network.Synchro(new java.util.HashMap<>(data.tous()), true));
        // Skins personnalisés (fichier / lien) : il reçoit ceux des joueurs en ligne, les autres reçoivent le sien.
        for (ServerPlayer autre : sp.server.getPlayerList().getPlayers()) {
            SkinData s = data.skinActif(autre.getUUID());
            if (!s.vide()) envoyer(sp, new Network.SkinJoueur(autre.getUUID(), s));
        }
        SkinData mien = data.skinActif(sp.getUUID());
        if (!mien.vide()) {
            Network.SkinJoueur paquet = new Network.SkinJoueur(sp.getUUID(), mien);
            for (ServerPlayer autre : sp.server.getPlayerList().getPlayers()) {
                if (autre != sp) envoyer(autre, paquet);
            }
        }

        Personnage p = data.get(sp.getUUID());
        if (p == null) {
            demarrerCreation(sp, "", false);
            return;
        }
        ecrireTagPersistant(sp, p, data.nombre(sp.getUUID()));
        sp.refreshDisplayName();
        sp.refreshTabListName();
        // Plusieurs personnages : il choisit avec lequel il entre dans le royaume.
        if (data.nombre(sp.getUUID()) > 1 && aLeMod(sp)) {
            bloquer(sp, Mode.CHOIX);
            ouvrirChoix(sp, true, "");
        } else if (data.nombre(sp.getUUID()) > 1) {
            sp.sendSystemMessage(Component.literal("Tu joues " + p.nomComplet() + ". Pour changer de personnage : /personnage")
                    .withStyle(ChatFormatting.GOLD));
        }
    }

    @SubscribeEvent
    public static void deconnexion(PlayerEvent.PlayerLoggedOutEvent event) {
        BLOQUES.remove(event.getEntity().getUUID());
        BedrockCompat.oublier(event.getEntity().getUUID());
    }

    /** supplementaire = personnage en plus (staff / joueur autorisé) : la création peut être annulée. */
    private static void demarrerCreation(ServerPlayer sp, String erreur, boolean supplementaire) {
        bloquer(sp, supplementaire ? Mode.CREATION_SUPPLEMENTAIRE : Mode.CREATION_OBLIGATOIRE);
        if (aLeMod(sp)) {
            envoyer(sp, new Network.OuvrirCreation(erreur, supplementaire));
        } else if (BedrockCompat.estConsole(sp)) {
            // Joueur console : menu Bedrock (envoyé par le tick, après le chargement du monde).
            BedrockCompat.planifier(sp, supplementaire ? 0 : 60);
        } else {
            // Joueur sans le mod (console / Bedrock) : création par commande.
            if (!erreur.isEmpty()) sp.sendSystemMessage(Component.literal(erreur).withStyle(ChatFormatting.RED));
            sp.sendSystemMessage(Component.literal(supplementaire ? "⚜ Nouveau personnage ⚜" : "⚜ Création de ton personnage ⚜")
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            sp.sendSystemMessage(Component.literal("Choisis ta tête, ton corps et tes jambes (1 à " + SkinCatalog.COUNT + ") puis ton prénom et ton nom :")
                    .withStyle(ChatFormatting.YELLOW));
            sp.sendSystemMessage(Component.literal("/personnage creer <tête> <corps> <jambes> <Prénom> <Nom>").withStyle(ChatFormatting.WHITE));
            sp.sendSystemMessage(Component.literal("ou au hasard : /personnage aleatoire <Prénom> <Nom>").withStyle(ChatFormatting.WHITE));
            sp.sendSystemMessage(Component.literal("ou garder ton propre skin : /personnage monskin <Prénom> <Nom>").withStyle(ChatFormatting.WHITE));
            if (supplementaire) {
                sp.sendSystemMessage(Component.literal("Pour annuler : /personnage annuler").withStyle(ChatFormatting.GRAY));
            }
        }
    }

    private static void ouvrirChoix(ServerPlayer sp, boolean obligatoire, String message) {
        PersonnageData.Fiche f = PersonnageData.get(sp.server).fiche(sp.getUUID());
        if (f == null) return;
        PersonnageData data = PersonnageData.get(sp.server);
        java.util.List<SkinData> skins = new java.util.ArrayList<>();
        // Les skins HD peuvent être lourds : au-delà de 4 Mo, seul l'aperçu du personnage joué est garanti.
        long budget = 4L * 1024 * 1024;
        for (int i = 0; i < f.liste().size(); i++) {
            SkinData s = data.skin(sp.getUUID(), i);
            if (i != f.actif() && s.png().length > budget) s = SkinData.AUCUN;
            budget -= s.png().length;
            skins.add(s);
        }
        envoyer(sp, new Network.OuvrirChoix(new java.util.ArrayList<>(f.liste()), skins, f.actif(), maxPersonnages(sp), obligatoire, message));
    }

    // --------------------------------------------------------- création validée

    /** Création sans skin personnalisé (commandes, menus console). */
    public static String creerPersonnage(ServerPlayer sp, Personnage brut, boolean depuisEcran) {
        return creerPersonnage(sp, brut, SkinData.AUCUN, depuisEcran);
    }

    /** Valide et enregistre un personnage. Retourne null si OK, sinon le message d'erreur. */
    public static String creerPersonnage(ServerPlayer sp, Personnage brut, SkinData skinBrut, boolean depuisEcran) {
        Mode mode = mode(sp);
        if (mode != Mode.CREATION_OBLIGATOIRE && mode != Mode.CREATION_SUPPLEMENTAIRE) {
            return "Tu n'es pas en train de créer un personnage. Staff et joueurs autorisés : /personnage nouveau";
        }
        boolean supplementaire = mode == Mode.CREATION_SUPPLEMENTAIRE;
        Personnage p = new Personnage(brut.tete(), brut.corps(), brut.jambes(),
                Personnage.capitaliser(brut.prenom()), Personnage.capitaliser(brut.nom()));
        PersonnageData data = PersonnageData.get(sp.server);
        String erreur = p.verifier();
        SkinData skin = SkinData.AUCUN;
        if (erreur == null && p.perso()) {
            SkinsServeur.Resultat r = SkinsServeur.nettoyer(skinBrut.png(), skinBrut.fin());
            if (r.erreur() != null) erreur = r.erreur();
            else skin = r.skin();
        }
        if (erreur == null && Config.NOMS_UNIQUES.get() && data.nomPris(p.prenom(), p.nom())) {
            erreur = "Un habitant du royaume porte déjà le nom « " + p.nomComplet() + " ».";
        }
        if (erreur == null && supplementaire && data.nombre(sp.getUUID()) >= maxPersonnages(sp)) {
            erreur = "Tu as déjà ton nombre maximum de personnages (" + maxPersonnages(sp) + ").";
        }
        if (erreur != null) {
            if (depuisEcran) envoyer(sp, new Network.OuvrirCreation(erreur, supplementaire));
            return erreur;
        }

        PersonnageData.Fiche fiche = data.fiche(sp.getUUID());
        if (!supplementaire || fiche == null || fiche.liste().isEmpty()) {
            // Premier personnage : il garde les données déjà liées au compte.
            CompoundTag donnees = new CompoundTag();
            skin.ecrire(donnees);
            terminerCreation(sp, p, UUID.randomUUID(), donnees, false);
            return null;
        }
        // Personnage en plus : on range les données de l'actuel, le nouveau part de zéro.
        if (Liaisons.enCours(sp)) return "Un changement de personnage est déjà en cours, patiente un instant.";
        int ancien = fiche.actif();
        UUID ancienId = fiche.id(ancien);
        CompoundTag ancienneDonnees = fiche.donnees(ancien);
        UUID nouveauId = UUID.randomUUID();
        CompoundTag nouvellesDonnees = new CompoundTag();
        skin.ecrire(nouvellesDonnees);
        Liaisons.changer(sp, ancienId, ancienneDonnees, nouveauId, nouvellesDonnees,
                () -> {
                    data.modifie();
                    terminerCreation(sp, p, nouveauId, nouvellesDonnees, true);
                },
                err -> {
                    sp.sendSystemMessage(Component.literal(err).withStyle(ChatFormatting.RED));
                    if (depuisEcran) envoyer(sp, new Network.OuvrirCreation(err, true));
                });
        return null;
    }

    private static void terminerCreation(ServerPlayer sp, Personnage p, UUID id, CompoundTag donnees, boolean supplementaire) {
        PersonnageData data = PersonnageData.get(sp.server);
        data.ajouter(sp.getUUID(), p, id, donnees);
        BLOQUES.remove(sp.getUUID());
        appliquer(sp, p);

        CitizenPersonnage.LOGGER.info("Personnage créé : {} → {} ({}) [{} personnage(s)]",
                sp.getGameProfile().getName(), p.nomComplet(), p.descriptionSkin(), data.nombre(sp.getUUID()));

        if (supplementaire) {
            sp.sendSystemMessage(Component.literal("Nouveau personnage créé : tu joues maintenant " + p.nomComplet()
                    + ". Il repart de zéro (inventaire, banque, entreprise, faction, tenue) et doit se faire recenser.").withStyle(ChatFormatting.GOLD));
        } else {
            envoyerAuRecensement(sp);
            sp.sendSystemMessage(Component.literal("Bienvenue dans le royaume, " + p.nomComplet() + " !").withStyle(ChatFormatting.GOLD));
            sp.sendSystemMessage(Component.literal(Config.MESSAGE_RECENSEMENT.get()).withStyle(ChatFormatting.YELLOW));
        }
    }

    /** Le personnage devient celui que tout le monde voit (skin + nom). */
    private static void appliquer(ServerPlayer sp, Personnage p) {
        PersonnageData data = PersonnageData.get(sp.server);
        ecrireTagPersistant(sp, p, data.nombre(sp.getUUID()));
        // Le skin personnalisé part avant le personnage : la texture est prête quand le personnage change.
        Network.SkinJoueur skin = new Network.SkinJoueur(sp.getUUID(), data.skinActif(sp.getUUID()));
        Network.Synchro maj = new Network.Synchro(Map.of(sp.getUUID(), p), false);
        for (ServerPlayer autre : sp.server.getPlayerList().getPlayers()) {
            envoyer(autre, skin);
            envoyer(autre, maj);
        }
        sp.refreshDisplayName();
        sp.refreshTabListName();
    }

    public static void annulerCreation(ServerPlayer sp) {
        if (mode(sp) != Mode.CREATION_SUPPLEMENTAIRE) return;
        BLOQUES.remove(sp.getUUID());
        BedrockCompat.oublier(sp.getUUID());
        Personnage p = PersonnageData.get(sp.server).get(sp.getUUID());
        if (p != null) sp.sendSystemMessage(Component.literal("Création annulée : tu restes " + p.nomComplet() + ".").withStyle(ChatFormatting.GRAY));
    }

    // ------------------------------------------------------ modification du skin

    /**
     * Change l'apparence du personnage joué (catalogue, son propre skin ou skin personnalisé).
     * Le prénom et le nom ne changent pas. Retourne null si OK, sinon l'erreur.
     */
    @Nullable
    public static String modifierSkin(ServerPlayer sp, Personnage brut, SkinData skinBrut, boolean depuisEcran) {
        PersonnageData data = PersonnageData.get(sp.server);
        Personnage actuel = data.get(sp.getUUID());
        String erreur = null;
        Personnage p = null;
        SkinData skin = SkinData.AUCUN;
        if (actuel == null || enCreation(sp)) {
            erreur = "Crée ou choisis d'abord ton personnage.";
        } else if (!Config.lire(Config.MODIFICATION_SKIN, true) && !sp.hasPermissions(2) && !demandeSkinActive(sp)) {
            erreur = "La modification du skin est désactivée sur ce serveur.";
        } else if (Liaisons.enCours(sp)) {
            erreur = "Un changement de personnage est en cours, patiente un instant.";
        } else {
            p = actuel.avecSkin(brut.tete(), brut.corps(), brut.jambes());
            erreur = p.verifier();
            if (erreur == null && p.perso()) {
                SkinsServeur.Resultat r = SkinsServeur.nettoyer(skinBrut.png(), skinBrut.fin());
                if (r.erreur() != null) erreur = r.erreur();
                else skin = r.skin();
            }
        }
        if (erreur != null) {
            if (depuisEcran && actuel != null) {
                envoyer(sp, new Network.OuvrirModification(actuel, data.skinActif(sp.getUUID()), erreur));
            }
            return erreur;
        }
        DEMANDES_SKIN.remove(sp.getUUID());
        data.modifierSkinActif(sp.getUUID(), p, skin);
        appliquer(sp, p);
        CitizenPersonnage.LOGGER.info("Skin modifié : {} ({}) → {}", sp.getGameProfile().getName(), p.nomComplet(), p.descriptionSkin());
        sp.sendSystemMessage(Component.literal("Apparence de " + p.nomComplet() + " modifiée (" + p.descriptionSkin() + ").")
                .withStyle(ChatFormatting.GOLD));
        return null;
    }

    private static int cmdSkin(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer sp = c.getSource().getPlayerOrException();
        PersonnageData data = PersonnageData.get(sp.server);
        Personnage p = data.get(sp.getUUID());
        if (p == null || enCreation(sp)) {
            c.getSource().sendFailure(Component.literal("Crée ou choisis d'abord ton personnage."));
            return 0;
        }
        if (aLeMod(sp)) {
            envoyer(sp, new Network.OuvrirModification(p, data.skinActif(sp.getUUID()), ""));
            return 1;
        }
        sp.sendSystemMessage(Component.literal("⚜ Changer l'apparence de " + p.nomComplet() + " ⚜").withStyle(ChatFormatting.GOLD));
        sp.sendSystemMessage(Component.literal("/personnage skin lien <lien vers un skin PNG 64×64>").withStyle(ChatFormatting.WHITE));
        sp.sendSystemMessage(Component.literal("/personnage skin lien_bras_fins <lien> (modèle aux bras fins)").withStyle(ChatFormatting.WHITE));
        sp.sendSystemMessage(Component.literal("/personnage skin numeros <tête> <corps> <jambes>").withStyle(ChatFormatting.WHITE));
        sp.sendSystemMessage(Component.literal("/personnage skin monskin").withStyle(ChatFormatting.WHITE));
        return 1;
    }

    /** Un admin a demandé à ce joueur de changer son skin (valable 15 minutes). */
    private static boolean demandeSkinActive(ServerPlayer sp) {
        Long fin = DEMANDES_SKIN.get(sp.getUUID());
        if (fin == null) return false;
        if (System.currentTimeMillis() > fin) {
            DEMANDES_SKIN.remove(sp.getUUID());
            return false;
        }
        return true;
    }

    /** /cperso skin <joueurs> : le joueur reçoit un message cliquable qui ouvre la modification de son skin. */
    private static int cmdDemanderSkin(CommandContext<CommandSourceStack> c, java.util.Collection<ServerPlayer> cibles) {
        PersonnageData data = PersonnageData.get(c.getSource().getServer());
        int n = 0;
        for (ServerPlayer cible : cibles) {
            Personnage p = data.get(cible.getUUID());
            if (p == null || enCreation(cible)) {
                c.getSource().sendFailure(Component.literal(cible.getGameProfile().getName()
                        + " n'a pas encore de personnage : demande ignorée."));
                continue;
            }
            DEMANDES_SKIN.put(cible.getUUID(), System.currentTimeMillis() + DUREE_DEMANDE_MS);
            MutableComponent bouton = Component.literal("[ Modifier mon skin ]").withStyle(Style.EMPTY
                    .withColor(ChatFormatting.AQUA).withBold(true)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/personnage skin"))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            Component.literal("Clique pour ouvrir la modification de ton skin"))));
            cible.sendSystemMessage(Component.literal("⚜ ").withStyle(ChatFormatting.GOLD)
                    .append(Component.literal("Le staff te demande de modifier l'apparence de ")
                            .withStyle(ChatFormatting.YELLOW))
                    .append(Component.literal(p.nomComplet()).withStyle(ChatFormatting.GOLD))
                    .append(Component.literal(". ").withStyle(ChatFormatting.YELLOW))
                    .append(bouton));
            n++;
        }
        int total = n;
        if (total > 0) {
            c.getSource().sendSuccess(() -> Component.literal("Demande de changement de skin envoyée à "
                    + total + " joueur(s). Elle reste valable 15 minutes."), true);
        }
        return total;
    }

    private static int cmdSkinNumeros(CommandContext<CommandSourceStack> c, int t, int co, int j) throws CommandSyntaxException {
        ServerPlayer sp = c.getSource().getPlayerOrException();
        Personnage p = PersonnageData.get(sp.server).get(sp.getUUID());
        String erreur = modifierSkin(sp, p == null ? new Personnage(t, co, j, "", "") : p.avecSkin(t, co, j), SkinData.AUCUN, false);
        if (erreur != null) {
            c.getSource().sendFailure(Component.literal(erreur));
            return 0;
        }
        return 1;
    }

    private static int cmdSkinLien(CommandContext<CommandSourceStack> c, boolean fin) throws CommandSyntaxException {
        ServerPlayer sp = c.getSource().getPlayerOrException();
        String lien = StringArgumentType.getString(c, "lien");
        Personnage p = PersonnageData.get(sp.server).get(sp.getUUID());
        if (p == null || enCreation(sp)) {
            c.getSource().sendFailure(Component.literal("Crée ou choisis d'abord ton personnage."));
            return 0;
        }
        sp.sendSystemMessage(Component.literal("Téléchargement du skin…").withStyle(ChatFormatting.GRAY));
        UUID uuid = sp.getUUID();
        MinecraftServer server = sp.server;
        SkinsServeur.telecharger(lien, fin).thenAccept(r -> server.execute(() -> {
            ServerPlayer joueur = server.getPlayerList().getPlayer(uuid);
            if (joueur == null) return;
            if (r.erreur() != null) {
                joueur.sendSystemMessage(Component.literal(r.erreur()).withStyle(ChatFormatting.RED));
                return;
            }
            Personnage actuel = PersonnageData.get(server).get(uuid);
            if (actuel == null) return;
            String erreur = modifierSkin(joueur, actuel.avecSkin(Personnage.PERSO, Personnage.PERSO, Personnage.PERSO), r.skin(), false);
            if (erreur != null) joueur.sendSystemMessage(Component.literal(erreur).withStyle(ChatFormatting.RED));
        }));
        return 1;
    }

    // ------------------------------------------------------ plusieurs personnages

    /** Actions de l'écran de choix (et des commandes). Retourne null si OK, sinon l'erreur. */
    @Nullable
    public static String actionChoix(ServerPlayer sp, int action, int index, boolean depuisEcran) {
        PersonnageData data = PersonnageData.get(sp.server);
        Mode mode = mode(sp);
        boolean obligatoire = mode == Mode.CHOIX;
        if (mode == Mode.CREATION_OBLIGATOIRE) return "Crée d'abord ton personnage.";
        String erreur = null;
        switch (action) {
            case Network.ActionChoix.JOUER -> {
                PersonnageData.Fiche f = data.fiche(sp.getUUID());
                if (f == null || index < 0 || index >= f.liste().size()) {
                    erreur = "Personnage introuvable.";
                } else if (index == f.actif()) {
                    // Même personnage : rien à échanger.
                    BLOQUES.remove(sp.getUUID());
                    Personnage p = data.get(sp.getUUID());
                    appliquer(sp, p);
                    sp.sendSystemMessage(Component.literal("Tu joues " + p.nomComplet() + ".").withStyle(ChatFormatting.GOLD));
                    return null;
                } else if (Liaisons.enCours(sp)) {
                    erreur = "Un changement de personnage est déjà en cours, patiente un instant.";
                } else {
                    int ancien = f.actif();
                    Liaisons.changer(sp, f.id(ancien), f.donnees(ancien), f.id(index), f.donnees(index),
                            () -> {
                                data.changerActif(sp.getUUID(), index);
                                data.modifie();
                                BLOQUES.remove(sp.getUUID());
                                Personnage p = data.get(sp.getUUID());
                                appliquer(sp, p);
                                sp.sendSystemMessage(Component.literal("Tu joues maintenant " + p.nomComplet() + ".").withStyle(ChatFormatting.GOLD));
                            },
                            err -> {
                                sp.sendSystemMessage(Component.literal(err).withStyle(ChatFormatting.RED));
                                if (depuisEcran && aLeMod(sp)) ouvrirChoix(sp, obligatoire, err);
                            });
                    return null;
                }
            }
            case Network.ActionChoix.NOUVEAU -> {
                int max = maxPersonnages(sp);
                if (data.nombre(sp.getUUID()) >= max) {
                    erreur = max <= 1 ? "Seuls le staff et les joueurs autorisés peuvent avoir plusieurs personnages."
                            : "Tu as déjà ton nombre maximum de personnages (" + max + ").";
                } else {
                    demarrerCreation(sp, "", true);
                    return null;
                }
            }
            case Network.ActionChoix.SUPPRIMER -> {
                PersonnageData.Fiche f = data.fiche(sp.getUUID());
                Personnage cible = f != null && index >= 0 && index < f.liste().size() ? f.liste().get(index) : null;
                if (cible != null && f.actif() == index) {
                    erreur = "Tu joues ce personnage : joue d'abord un autre personnage pour pouvoir le supprimer.";
                } else if (cible == null || Liaisons.enCours(sp) || !data.supprimer(sp.getUUID(), index)) {
                    erreur = "Impossible de supprimer ce personnage (il doit t'en rester au moins un).";

                } else {
                    CitizenPersonnage.LOGGER.info("Personnage supprimé : {} → {}", sp.getGameProfile().getName(), cible.nomComplet());
                    String msg = cible.nomComplet() + " a été supprimé (avec son inventaire).";
                    if (depuisEcran) ouvrirChoix(sp, obligatoire, msg);
                    else sp.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.GRAY));
                    return null;
                }
            }
            case Network.ActionChoix.FERMER -> {
                if (!obligatoire) return null;
                erreur = "Choisis d'abord le personnage avec lequel tu entres dans le royaume.";
            }
            default -> erreur = "Action inconnue.";
        }
        if (depuisEcran && aLeMod(sp)) ouvrirChoix(sp, obligatoire, erreur);
        return erreur;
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
    private static void ecrireTagPersistant(ServerPlayer sp, Personnage p, int nombre) {
        CompoundTag t = p.toTag();
        t.putInt("nombre", nombre);
        sp.getPersistentData().put(TAG_PERSISTANT, t);
    }

    // ------------------------------------------------- blocage avant la création

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        Ancre a = BLOQUES.get(sp.getUUID());
        if (a == null) return;
        sp.fallDistance = 0;
        if (sp.position().distanceToSqr(a.pos()) > 0.25) {
            sp.connection.teleport(a.pos().x, a.pos().y, a.pos().z, a.yaw(), a.pitch());
        }
        // Rappel régulier pour les joueurs sans le mod.
        if (a.mode() != Mode.CHOIX && !aLeMod(sp) && BedrockCompat.estConsole(sp)) {
            BedrockCompat.tick(sp, a.mode() == Mode.CREATION_SUPPLEMENTAIRE);
            return;
        }
        if (sp.tickCount % 400 == 0 && !aLeMod(sp) && a.mode() != Mode.CHOIX) {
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
                                        RANDOM.nextInt(SkinCatalog.COUNT)))))
                // Modifier l'apparence du personnage joué
                .then(Commands.literal("skin")
                        .executes(ServerEvents::cmdSkin)
                        .then(Commands.literal("lien")
                                .then(Commands.argument("lien", StringArgumentType.greedyString())
                                        .executes(c -> cmdSkinLien(c, false))))
                        .then(Commands.literal("lien_bras_fins")
                                .then(Commands.argument("lien", StringArgumentType.greedyString())
                                        .executes(c -> cmdSkinLien(c, true))))
                        .then(Commands.literal("monskin")
                                .executes(c -> cmdSkinNumeros(c, Personnage.MON_SKIN, Personnage.MON_SKIN, Personnage.MON_SKIN)))
                        .then(Commands.literal("numeros")
                                .then(Commands.argument("tete", IntegerArgumentType.integer(1, SkinCatalog.COUNT))
                                        .then(Commands.argument("corps", IntegerArgumentType.integer(1, SkinCatalog.COUNT))
                                                .then(Commands.argument("jambes", IntegerArgumentType.integer(1, SkinCatalog.COUNT))
                                                        .executes(c -> cmdSkinNumeros(c,
                                                                IntegerArgumentType.getInteger(c, "tete") - 1,
                                                                IntegerArgumentType.getInteger(c, "corps") - 1,
                                                                IntegerArgumentType.getInteger(c, "jambes") - 1)))))))
                // Plusieurs personnages (staff et joueurs autorisés)
                .then(Commands.literal("liste").executes(ServerEvents::cmdListe))
                .then(Commands.literal("nouveau").executes(c -> cmdAction(c, Network.ActionChoix.NOUVEAU, 0)))
                .then(Commands.literal("changer")
                        .then(Commands.argument("numero", IntegerArgumentType.integer(1, 20))
                                .executes(c -> cmdAction(c, Network.ActionChoix.JOUER, IntegerArgumentType.getInteger(c, "numero") - 1))))
                .then(Commands.literal("supprimer")
                        .then(Commands.argument("numero", IntegerArgumentType.integer(1, 20))
                                .executes(c -> cmdAction(c, Network.ActionChoix.SUPPRIMER, IntegerArgumentType.getInteger(c, "numero") - 1))))
                .then(Commands.literal("annuler").executes(c -> {
                    annulerCreation(c.getSource().getPlayerOrException());
                    return 1;
                })));

        d.register(Commands.literal("cperso")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("reset")
                        .then(Commands.argument("joueurs", EntityArgument.players())
                                .executes(c -> cmdReset(c, EntityArgument.getPlayers(c, "joueurs")))))
                .then(Commands.literal("info")
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .executes(c -> cmdInfo(c, EntityArgument.getPlayer(c, "joueur")))))
                .then(Commands.literal("autoriser")
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .executes(c -> cmdAutoriser(c, EntityArgument.getPlayer(c, "joueur"), Config.MAX_AUTORISE.get()))
                                .then(Commands.argument("max", IntegerArgumentType.integer(2, 20))
                                        .executes(c -> cmdAutoriser(c, EntityArgument.getPlayer(c, "joueur"),
                                                IntegerArgumentType.getInteger(c, "max"))))))
                .then(Commands.literal("interdire")
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .executes(c -> {
                                    ServerPlayer cible = EntityArgument.getPlayer(c, "joueur");
                                    boolean ok = PersonnageData.get(cible.server).interdire(cible.getUUID());
                                    String n = cible.getGameProfile().getName();
                                    c.getSource().sendSuccess(() -> Component.literal(ok
                                            ? n + " ne peut plus créer de nouveaux personnages (ceux qu'il a déjà sont gardés)."
                                            : n + " n'était pas autorisé."), true);
                                    return ok ? 1 : 0;
                                })))
                .then(Commands.literal("skin")
                        .then(Commands.argument("joueurs", EntityArgument.players())
                                .executes(c -> cmdDemanderSkin(c, EntityArgument.getPlayers(c, "joueurs")))))
                .then(Commands.literal("autorises").executes(ServerEvents::cmdAutorises))
                .then(Commands.literal("recensement")
                        .then(Commands.literal("definir").executes(ServerEvents::cmdDefinirRecensement))
                        .then(Commands.literal("retirer").executes(c -> {
                            PersonnageData.get(c.getSource().getServer()).setRecensement(null);
                            c.getSource().sendSuccess(() -> Component.literal("Point du recensement retiré : les nouveaux personnages restent au spawn."), true);
                            return 1;
                        })))
                .then(Commands.literal("stats").executes(c -> {
                    PersonnageData data = PersonnageData.get(c.getSource().getServer());
                    int n = data.total();
                    c.getSource().sendSuccess(() -> Component.literal(n + " personnage(s) pour " + data.tous().size() + " joueur(s), "
                            + data.autorises().size() + " joueur(s) autorisé(s) à en avoir plusieurs, " + BLOQUES.size()
                            + " joueur(s) en création, " + SkinCatalog.COUNT + " skins disponibles."), false);
                    return n;
                })));
    }

    private static int cmdPersonnage(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer sp = c.getSource().getPlayerOrException();
        Mode mode = mode(sp);
        if (mode == Mode.CREATION_OBLIGATOIRE || mode == Mode.CREATION_SUPPLEMENTAIRE) {
            if (!aLeMod(sp) && BedrockCompat.estConsole(sp)) {
                BedrockCompat.planifier(sp, 0);
            } else {
                demarrerCreation(sp, "", mode == Mode.CREATION_SUPPLEMENTAIRE);
            }
            return 1;
        }
        PersonnageData data = PersonnageData.get(sp.server);
        if (!aLeMod(sp) && BedrockCompat.estConsole(sp) && (data.nombre(sp.getUUID()) > 1 || maxPersonnages(sp) > 1)) {
            BedrockCompat.envoyerChoix(sp, "");
            return 1;
        }
        if (mode == Mode.CHOIX || (aLeMod(sp) && (data.nombre(sp.getUUID()) > 1 || maxPersonnages(sp) > 1))) {
            ouvrirChoix(sp, mode == Mode.CHOIX, "");
            return 1;
        }
        Personnage p = data.get(sp.getUUID());
        if (p != null) {
            sp.sendSystemMessage(Component.literal("Ton personnage : " + p.nomComplet() + " (" + p.descriptionSkin() + ")")
                    .withStyle(ChatFormatting.GOLD));
        }
        return 1;
    }

    private static int cmdListe(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer sp = c.getSource().getPlayerOrException();
        PersonnageData.Fiche f = PersonnageData.get(sp.server).fiche(sp.getUUID());
        if (f == null) {
            c.getSource().sendFailure(Component.literal("Tu n'as pas encore de personnage."));
            return 0;
        }
        sp.sendSystemMessage(Component.literal("⚜ Tes personnages (" + f.liste().size() + " / " + maxPersonnages(sp) + ") ⚜")
                .withStyle(ChatFormatting.GOLD));
        for (int i = 0; i < f.liste().size(); i++) {
            Personnage p = f.liste().get(i);
            MutableComponent ligne = Component.literal((i + 1) + ". " + p.nomComplet() + " — " + p.descriptionSkin() + " ")
                    .withStyle(i == f.actif() ? ChatFormatting.YELLOW : ChatFormatting.WHITE);
            if (i == f.actif()) {
                ligne.append(Component.literal("(joué)").withStyle(ChatFormatting.GREEN));
            } else {
                ligne.append(Component.literal("[jouer]").withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/personnage changer " + (i + 1)))));
            }
            sp.sendSystemMessage(ligne);
        }
        if (f.liste().size() < maxPersonnages(sp)) {
            sp.sendSystemMessage(Component.literal("[créer un nouveau personnage]").withStyle(Style.EMPTY.withColor(ChatFormatting.GOLD)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/personnage nouveau"))));
        }
        return f.liste().size();
    }

    private static int cmdAction(CommandContext<CommandSourceStack> c, int action, int index) throws CommandSyntaxException {
        String erreur = actionChoix(c.getSource().getPlayerOrException(), action, index, false);
        if (erreur != null) {
            c.getSource().sendFailure(Component.literal(erreur));
            return 0;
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
            BLOQUES.remove(sp.getUUID());
            demarrerCreation(sp, "", false);
        }
        c.getSource().sendSuccess(() -> Component.literal(joueurs.size() + " joueur(s) renvoyé(s) à la création de personnage (tous leurs personnages sont effacés)."), true);
        return joueurs.size();
    }

    private static int cmdInfo(CommandContext<CommandSourceStack> c, ServerPlayer cible) {
        PersonnageData data = PersonnageData.get(c.getSource().getServer());
        PersonnageData.Fiche f = data.fiche(cible.getUUID());
        String pseudo = cible.getGameProfile().getName();
        if (f == null) {
            c.getSource().sendSuccess(() -> Component.literal(pseudo + " n'a pas encore de personnage."), false);
            return 0;
        }
        int max = maxPersonnages(cible);
        c.getSource().sendSuccess(() -> Component.literal(pseudo + " : " + f.liste().size() + " personnage(s), maximum " + max + " ")
                .append(Component.literal("[reset]").withStyle(Style.EMPTY.withColor(ChatFormatting.RED)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/cperso reset " + pseudo)))), false);
        for (int i = 0; i < f.liste().size(); i++) {
            Personnage p = f.liste().get(i);
            String ligne = "  " + (i + 1) + ". " + p.nomComplet() + " — " + p.descriptionSkin() + (i == f.actif() ? " (joué)" : "");
            c.getSource().sendSuccess(() -> Component.literal(ligne), false);
        }
        return f.liste().size();
    }

    private static int cmdAutoriser(CommandContext<CommandSourceStack> c, ServerPlayer cible, int max) {
        PersonnageData.get(cible.server).autoriser(cible.getUUID(), max);
        String n = cible.getGameProfile().getName();
        c.getSource().sendSuccess(() -> Component.literal(n + " peut maintenant avoir jusqu'à " + max + " personnages."), true);
        cible.sendSystemMessage(Component.literal("Tu peux maintenant avoir jusqu'à " + max + " personnages : /personnage")
                .withStyle(ChatFormatting.GOLD));
        return 1;
    }

    private static int cmdAutorises(CommandContext<CommandSourceStack> c) {
        MinecraftServer server = c.getSource().getServer();
        Map<UUID, Integer> aut = PersonnageData.get(server).autorises();
        if (aut.isEmpty()) {
            c.getSource().sendSuccess(() -> Component.literal("Aucun joueur autorisé (le staff OP a droit à "
                    + Config.MAX_STAFF.get() + " personnages)."), false);
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.literal("Joueurs autorisés à avoir plusieurs personnages :"), false);
        aut.forEach((uuid, max) -> {
            ServerPlayer en_ligne = server.getPlayerList().getPlayer(uuid);
            String nom = en_ligne != null ? en_ligne.getGameProfile().getName() : uuid.toString();
            if (en_ligne == null && server.getProfileCache() != null) {
                nom = server.getProfileCache().get(uuid).map(GameProfile::getName).orElse(nom);
            }
            String ligne = "  " + nom + " : " + max + " personnages";
            c.getSource().sendSuccess(() -> Component.literal(ligne), false);
        });
        return aut.size();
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
