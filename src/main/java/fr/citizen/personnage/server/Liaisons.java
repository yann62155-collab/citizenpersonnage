package fr.citizen.personnage.server;

import fr.citizen.personnage.CitizenPersonnage;
import fr.citizen.personnage.Config;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.attachment.AttachmentType;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Changement de personnage dans les autres mods Citizen (appels par réflexion, chaque mod reste optionnel) :
 * - Citizen Economy : banque, entreprises, recensement (donc la liste Tab), employé de la couronne… ;
 * - Citizen Factions : faction, grade, liens avec les dragons ;
 * - Citizen Tailleur : tenue portée ;
 * - Citizen Métiers : relit tout de suite les métiers du joueur ;
 * - et l'inventaire + le coffre de l'Ender (rangés par Citizen Personnage lui-même).
 * Le personnage joué utilise l'UUID du compte ; les autres sont rangés sous leur propre identifiant.
 */
final class Liaisons {
    private Liaisons() {}

    private static final Set<UUID> EN_COURS = ConcurrentHashMap.newKeySet();

    static boolean enCours(ServerPlayer sp) {
        return EN_COURS.contains(sp.getUUID());
    }

    /**
     * Range les données du compte sous « ancienId » (et la tenue dans « ancienneDonnees »),
     * puis reprend celles de « nouveauId ». « fin » est appelé sur le thread serveur si tout a réussi.
     */
    static void changer(ServerPlayer sp, UUID ancienId, CompoundTag ancienneDonnees,
                        UUID nouveauId, CompoundTag nouvellesDonnees, Runnable fin, Consumer<String> echec) {
        UUID compte = sp.getUUID();
        if (!EN_COURS.add(compte)) {
            echec.accept("Un changement de personnage est déjà en cours, patiente un instant.");
            return;
        }
        String pseudo = sp.getGameProfile().getName();
        CompletableFuture<?> eco;
        try {
            eco = economie(compte, ancienId, nouveauId, pseudo);
        } catch (Throwable t) {
            eco = CompletableFuture.failedFuture(t);
        }
        eco.whenComplete((ok, err) -> sp.server.execute(() -> {
            try {
                if (err != null) {
                    CitizenPersonnage.LOGGER.error("Changement de personnage refusé par Citizen Economy pour {}", pseudo, err);
                    echec.accept("Le changement de personnage a échoué (Citizen Economy). Rien n'a été modifié.");
                    return;
                }
                if (sp.hasDisconnected()) {
                    // Le joueur est parti pendant l'échange : on remet Citizen Economy comme avant.
                    CitizenPersonnage.LOGGER.warn("{} s'est déconnecté pendant le changement de personnage : annulation", pseudo);
                    try {
                        economie(compte, nouveauId, ancienId, pseudo);
                    } catch (Throwable ignored) {
                    }
                    return;
                }
                inventaire(sp, ancienneDonnees, nouvellesDonnees);
                factions(compte, ancienId, nouveauId);
                tailleur(sp, ancienneDonnees, nouvellesDonnees);
                metiers(compte);
                fin.run();
                sauvegarder(sp);
            } finally {
                EN_COURS.remove(compte);
            }
        }));
    }

    // -------------------------------------------------------------- Inventaire

    /**
     * Range l'inventaire (armure et main secondaire comprises) et le coffre de l'Ender du personnage quitté,
     * puis donne ceux du personnage repris (vides pour un nouveau personnage).
     */
    private static void inventaire(ServerPlayer sp, CompoundTag ancienne, CompoundTag nouvelle) {
        if (!Config.lire(Config.INVENTAIRE_PAR_PERSONNAGE, true)) return;
        try {
            // Ferme le coffre ou l'atelier ouvert : l'objet tenu à la souris et la grille de craft reviennent dans l'inventaire.
            sp.closeContainer();
            sp.inventoryMenu.removed(sp);
            ancienne.put("inventaire", sp.getInventory().save(new ListTag()));
            ancienne.put("coffreEnder", sp.getEnderChestInventory().createTag(sp.registryAccess()));

            sp.getInventory().clearContent();
            sp.getEnderChestInventory().clearContent();
            sp.getInventory().load(nouvelle.getList("inventaire", Tag.TAG_COMPOUND));
            sp.getEnderChestInventory().fromTag(nouvelle.getList("coffreEnder", Tag.TAG_COMPOUND), sp.registryAccess());
            // Ces objets sont maintenant sur le joueur : on n'en garde pas de copie (pas de duplication possible).
            nouvelle.remove("inventaire");
            nouvelle.remove("coffreEnder");

            sp.getInventory().setChanged();
            sp.inventoryMenu.sendAllDataToRemote();
        } catch (Throwable t) {
            CitizenPersonnage.LOGGER.error("Changement d'inventaire impossible pour {}", sp.getGameProfile().getName(), t);
        }
    }

    /** Enregistre tout de suite le joueur et les personnages (évite toute perte ou copie d'objets en cas de crash). */
    private static void sauvegarder(ServerPlayer sp) {
        try {
            sp.server.getPlayerList().saveAll();
            sp.server.overworld().getDataStorage().save();
        } catch (Throwable t) {
            CitizenPersonnage.LOGGER.warn("Sauvegarde après changement de personnage impossible", t);
        }
    }

    // ---------------------------------------------------------------- Economy

    private static CompletableFuture<?> economie(UUID compte, UUID ancien, UUID nouveau, String pseudo) throws Exception {
        if (!ModList.get().isLoaded("citizeneconomy")) return CompletableFuture.completedFuture(null);
        Class<?> api;
        try {
            api = Class.forName("fr.citizen.economy.api.Personnages");
        } catch (ClassNotFoundException e) {
            CitizenPersonnage.LOGGER.warn("Citizen Economy trop ancien (0.1.2 minimum) : banque et recensement partagés entre les personnages");
            return CompletableFuture.completedFuture(null);
        }
        Method m = api.getMethod("changer", UUID.class, UUID.class, UUID.class, String.class);
        return (CompletableFuture<?>) m.invoke(null, compte, ancien, nouveau, pseudo);
    }

    // ---------------------------------------------------------------- Factions

    private static void factions(UUID compte, UUID ancien, UUID nouveau) {
        if (!ModList.get().isLoaded("citizenfactions")) return;
        try {
            Class<?> api = Class.forName("fr.citizen.factions.api.Personnages");
            api.getMethod("changer", UUID.class, UUID.class, UUID.class).invoke(null, compte, ancien, nouveau);
        } catch (ClassNotFoundException e) {
            CitizenPersonnage.LOGGER.warn("Citizen Factions trop ancien (1.5.0 minimum) : factions partagées entre les personnages");
        } catch (Throwable t) {
            CitizenPersonnage.LOGGER.error("Changement de personnage dans Citizen Factions impossible", t);
        }
    }

    // ---------------------------------------------------------------- Tailleur

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void tailleur(ServerPlayer sp, CompoundTag ancienne, CompoundTag nouvelle) {
        if (!ModList.get().isLoaded("citizentailleur")) return;
        try {
            Class<?> attachments = Class.forName("fr.citizen.tailleur.ModAttachments");
            Supplier<AttachmentType<?>> sup = (Supplier<AttachmentType<?>>) attachments.getField("OUTFIT").get(null);
            Object tenue = sp.getData((AttachmentType) sup.get());
            Map<String, String> pieces = (Map<String, String>) tenue.getClass().getMethod("pieces").invoke(tenue);
            CompoundTag t = new CompoundTag();
            pieces.forEach(t::putString);
            ancienne.put("tenue", t);

            Map<String, String> nouvellesPieces = new HashMap<>();
            CompoundTag nt = nouvelle.getCompound("tenue");
            for (String k : nt.getAllKeys()) nouvellesPieces.put(k, nt.getString(k));
            Class<?> outfit = Class.forName("fr.citizen.tailleur.Outfit");
            Constructor<?> ctor = outfit.getConstructor(Map.class);
            Object nouvelleTenue = ctor.newInstance(nouvellesPieces);
            Class<?> net = Class.forName("fr.citizen.tailleur.network.ModNetwork");
            net.getMethod("setOutfit", ServerPlayer.class, outfit).invoke(null, sp, nouvelleTenue);
        } catch (Throwable t) {
            CitizenPersonnage.LOGGER.error("Changement de tenue (Citizen Tailleur) impossible", t);
        }
    }

    // ---------------------------------------------------------------- Métiers

    private static void metiers(UUID compte) {
        if (!ModList.get().isLoaded("citizenmetiers")) return;
        try {
            Class.forName("fr.citizen.metiers.Jobs").getMethod("forget", UUID.class).invoke(null, compte);
        } catch (Throwable ignored) {
            // ancien Citizen Métiers : il relira de lui-même sous 20 secondes
        }
    }
}
