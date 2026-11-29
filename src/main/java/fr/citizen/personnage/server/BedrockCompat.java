package fr.citizen.personnage.server;

import fr.citizen.personnage.CitizenPersonnage;
import fr.citizen.personnage.SkinCatalog;
import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.PersonnageData;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Joueurs console (Xbox, PlayStation, Switch, mobile) : la création et le choix des personnages
 * passent par les menus natifs Bedrock de Citizen Bedrock (formulaires), sans dépendance de compilation
 * (appel par réflexion, uniquement si le mod citizenbedrock est présent sur le serveur).
 */
final class BedrockCompat {
    private BedrockCompat() {}

    private static final Random RANDOM = new Random();
    private static Boolean disponible;
    private static Method isBedrock, custom, simple;

    /** Joueur → tick serveur à partir duquel on peut (re)envoyer le menu de création. */
    private static final Map<UUID, Long> PROCHAIN_ENVOI = new ConcurrentHashMap<>();
    /** Joueur → valeurs déjà saisies (gardées si le serveur refuse le nom). */
    private static final Map<UUID, Saisie> SAISIES = new ConcurrentHashMap<>();

    private record Saisie(String prenom, String nom, int apparence, String tete, String corps, String jambes) {}

    private static boolean init() {
        if (disponible != null) return disponible;
        disponible = false;
        if (!ModList.get().isLoaded("citizenbedrock")) return false;
        try {
            Class<?> players = Class.forName("fr.citizen.bedrock.BedrockPlayers");
            isBedrock = players.getMethod("isBedrock", ServerPlayer.class);
            Class<?> forms = Class.forName("fr.citizen.bedrock.forms.BedrockForms");
            custom = forms.getMethod("custom", String.class);
            simple = forms.getMethod("simple", String.class, String.class);
            disponible = true;
            CitizenPersonnage.LOGGER.info("Citizen Bedrock détecté : création de personnage en menus console activée");
        } catch (ReflectiveOperationException e) {
            CitizenPersonnage.LOGGER.warn("Citizen Bedrock présent mais menus console introuvables : création par commandes", e);
        }
        return disponible;
    }

    static boolean estConsole(ServerPlayer sp) {
        if (!init()) return false;
        try {
            return (boolean) isBedrock.invoke(null, sp);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** Le menu de création sera envoyé dans « ticks » ticks. */
    static void planifier(ServerPlayer sp, int ticks) {
        PROCHAIN_ENVOI.put(sp.getUUID(), (long) sp.server.getTickCount() + ticks);
    }

    static void oublier(UUID uuid) {
        PROCHAIN_ENVOI.remove(uuid);
        SAISIES.remove(uuid);
    }

    /** Appelé à chaque tick d'un joueur bloqué : (r)envoie le menu de création s'il n'est pas ouvert. */
    static void tick(ServerPlayer sp, boolean supplementaire) {
        long maintenant = sp.server.getTickCount();
        Long prochain = PROCHAIN_ENVOI.get(sp.getUUID());
        if (prochain == null) {
            // Laisse le temps à la console de finir de charger le monde.
            PROCHAIN_ENVOI.put(sp.getUUID(), maintenant + 60);
            return;
        }
        if (maintenant < prochain) return;
        // Si le menu n'a jamais été reçu (chargement), on le renvoie au bout de 3 minutes.
        PROCHAIN_ENVOI.put(sp.getUUID(), maintenant + 3600);
        envoyerCreation(sp, "", supplementaire);
    }

    /** Menu de création. Retourne false si le menu n'a pas pu être envoyé. */
    static boolean envoyerCreation(ServerPlayer sp, String erreur, boolean supplementaire) {
        if (!init()) return false;
        Saisie s = SAISIES.getOrDefault(sp.getUUID(), new Saisie("", "", 1, "", "", ""));
        try {
            Object form = custom.invoke(null, supplementaire ? "Nouveau personnage" : "Création de ton personnage");
            Class<?> c = form.getClass();
            Method label = c.getMethod("label", String.class);
            Method input = c.getMethod("input", String.class, String.class, String.class);
            Method dropdown = c.getMethod("dropdown", String.class, List.class, int.class);

            StringBuilder intro = new StringBuilder();
            if (!erreur.isEmpty()) intro.append("§c").append(erreur).append("§r\n\n");
            intro.append(supplementaire
                    ? "§6Crée un personnage de plus.§r Ferme ce menu pour annuler."
                    : "§6Bienvenue dans le royaume !§r\nAvant d'entrer, crée ton personnage. Ensuite, rends-toi au bureau du recensement.");
            label.invoke(form, intro.toString());                                                   // 0
            input.invoke(form, "Prénom", "ex. Aldric", s.prenom());                                // 1
            input.invoke(form, "Nom de famille", "ex. Delaforge", s.nom());                        // 2
            dropdown.invoke(form, "Apparence", List.of(
                    "Mon propre skin (celui de mon compte)",
                    "Au hasard parmi les " + SkinCatalog.COUNT + " skins du royaume",
                    "Je choisis les numéros ci-dessous"), s.apparence());                          // 3
            label.invoke(form, "§7Numéros de 1 à " + SkinCatalog.COUNT
                    + " (seulement si tu choisis les numéros ; vide = au hasard). "
                    + "Les joueurs PC voient ce skin, sur console chacun garde son skin.");         // 4
            input.invoke(form, "Tête", "1 à " + SkinCatalog.COUNT, s.tete());                      // 5
            input.invoke(form, "Corps", "1 à " + SkinCatalog.COUNT, s.corps());                    // 6
            input.invoke(form, "Jambes", "1 à " + SkinCatalog.COUNT, s.jambes());                  // 7

            Consumer<List<String>> onSubmit = valeurs -> recevoir(sp, valeurs, supplementaire);
            Runnable onClose = () -> {
                if (supplementaire) {
                    ServerEvents.annulerCreation(sp);
                } else {
                    // Création obligatoire : le menu revient au bout de 2 secondes.
                    PROCHAIN_ENVOI.put(sp.getUUID(), sp.server.getTickCount() + 40L);
                }
            };
            c.getMethod("onSubmit", Consumer.class).invoke(form, onSubmit);
            c.getMethod("onClose", Runnable.class).invoke(form, onClose);
            return (boolean) c.getMethod("send", ServerPlayer.class).invoke(form, sp);
        } catch (ReflectiveOperationException | RuntimeException e) {
            CitizenPersonnage.LOGGER.error("Menu console de création impossible pour {}", sp.getGameProfile().getName(), e);
            return false;
        }
    }

    private static void recevoir(ServerPlayer sp, List<String> v, boolean supplementaire) {
        // Selon la version de la console, les textes (labels) sont présents ou non dans la réponse.
        int[] k = v.size() >= 8 ? new int[]{1, 2, 3, 5, 6, 7} : new int[]{0, 1, 2, 3, 4, 5};
        String prenom = valeur(v, k[0]).trim();
        String nom = valeur(v, k[1]).trim();
        int apparence = entier(valeur(v, k[2]), 1);
        String tete = valeur(v, k[3]).trim(), corps = valeur(v, k[4]).trim(), jambes = valeur(v, k[5]).trim();
        SAISIES.put(sp.getUUID(), new Saisie(prenom, nom, Math.max(0, Math.min(2, apparence)), tete, corps, jambes));

        int t, c, j;
        if (apparence == 0) {
            t = c = j = Personnage.MON_SKIN;
        } else if (apparence == 2) {
            Integer it = numero(tete), ic = numero(corps), ij = numero(jambes);
            if (it == null || ic == null || ij == null) {
                renvoyer(sp, "Les numéros doivent être entre 1 et " + SkinCatalog.COUNT + ".", supplementaire);
                return;
            }
            t = it;
            c = ic;
            j = ij;
        } else {
            t = RANDOM.nextInt(SkinCatalog.COUNT);
            c = RANDOM.nextInt(SkinCatalog.COUNT);
            j = RANDOM.nextInt(SkinCatalog.COUNT);
        }
        String erreur = ServerEvents.creerPersonnage(sp, new Personnage(t, c, j, prenom, nom), false);
        if (erreur != null) {
            renvoyer(sp, erreur, supplementaire);
        } else {
            oublier(sp.getUUID());
        }
    }

    private static void renvoyer(ServerPlayer sp, String erreur, boolean supplementaire) {
        PROCHAIN_ENVOI.put(sp.getUUID(), sp.server.getTickCount() + 3600L);
        envoyerCreation(sp, erreur, supplementaire);
    }

    /** Liste des personnages (staff / joueurs autorisés). */
    static boolean envoyerChoix(ServerPlayer sp, String message) {
        if (!init()) return false;
        PersonnageData data = PersonnageData.get(sp.server);
        PersonnageData.Fiche f = data.fiche(sp.getUUID());
        if (f == null) return false;
        int max = ServerEvents.maxPersonnages(sp);
        List<Personnage> liste = f.liste();
        try {
            StringBuilder txt = new StringBuilder();
            if (!message.isEmpty()) txt.append("§e").append(message).append("§r\n\n");
            txt.append("Tu joues §6").append(liste.get(Math.min(f.actif(), liste.size() - 1)).nomComplet())
                    .append("§r. Personnages : ").append(liste.size()).append(" / ").append(max);
            Object form = simple.invoke(null, "Tes personnages", txt.toString());
            Method button = form.getClass().getMethod("button", String.class);
            for (int i = 0; i < liste.size(); i++) {
                Personnage p = liste.get(i);
                button.invoke(form, p.nomComplet() + (i == f.actif() ? "\n§2(joué)" : "\n§8jouer ce personnage"));
            }
            boolean peutCreer = liste.size() < max;
            if (peutCreer) button.invoke(form, "§6+ Nouveau personnage");
            if (liste.size() > 1) button.invoke(form, "§cSupprimer un personnage");
            int n = liste.size();
            IntConsumer onClick = i -> {
                if (i < n) {
                    ServerEvents.actionChoix(sp, fr.citizen.personnage.network.Network.ActionChoix.JOUER, i, false);
                } else if (peutCreer && i == n) {
                    ServerEvents.actionChoix(sp, fr.citizen.personnage.network.Network.ActionChoix.NOUVEAU, 0, false);
                } else {
                    envoyerSuppression(sp);
                }
            };
            form.getClass().getMethod("onClick", IntConsumer.class).invoke(form, onClick);
            return (boolean) form.getClass().getMethod("send", ServerPlayer.class).invoke(form, sp);
        } catch (ReflectiveOperationException | RuntimeException e) {
            CitizenPersonnage.LOGGER.error("Menu console des personnages impossible", e);
            return false;
        }
    }

    private static void envoyerSuppression(ServerPlayer sp) {
        PersonnageData.Fiche f = PersonnageData.get(sp.server).fiche(sp.getUUID());
        if (f == null) return;
        List<Personnage> liste = f.liste();
        try {
            Object form = simple.invoke(null, "Supprimer un personnage", "§cAttention : c'est définitif.");
            Method button = form.getClass().getMethod("button", String.class);
            for (Personnage p : liste) button.invoke(form, p.nomComplet());
            IntConsumer onClick = i -> {
                String err = ServerEvents.actionChoix(sp, fr.citizen.personnage.network.Network.ActionChoix.SUPPRIMER, i, false);
                envoyerChoix(sp, err == null ? "Personnage supprimé." : err);
            };
            form.getClass().getMethod("onClick", IntConsumer.class).invoke(form, onClick);
            form.getClass().getMethod("onClose", Runnable.class).invoke(form, (Runnable) () -> envoyerChoix(sp, ""));
            form.getClass().getMethod("send", ServerPlayer.class).invoke(form, sp);
        } catch (ReflectiveOperationException | RuntimeException e) {
            CitizenPersonnage.LOGGER.error("Menu console de suppression impossible", e);
        }
    }

    private static String valeur(List<String> v, int i) {
        return i < v.size() && v.get(i) != null ? v.get(i) : "";
    }

    private static int entier(String s, int defaut) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return defaut;
        }
    }

    /** Numéro saisi (1..COUNT) → index (0..COUNT-1) ; vide = au hasard ; null si invalide. */
    @Nullable
    private static Integer numero(String s) {
        if (s.isEmpty()) return RANDOM.nextInt(SkinCatalog.COUNT);
        try {
            int n = Integer.parseInt(s);
            return n >= 1 && n <= SkinCatalog.COUNT ? n - 1 : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
