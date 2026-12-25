package fr.citizen.personnage.client;

import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.SkinData;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.file.Path;
import java.util.List;

/**
 * Skin personnalisé : choisir un fichier PNG sur l'ordinateur (bouton ou glisser-déposer dans la fenêtre)
 * ou coller un lien vers l'image (NameMC, site de skins, Discord…).
 */
public class SkinPersoScreen extends Screen {
    private static final int PANNEAU = 0xF01A1410;
    private static final int OR = 0xFFC9A54E;
    private static final int OR_SOMBRE = 0xFF7A6230;
    private static final int ROUGE = 0xFF6B1A1A;
    private static final int PARCHEMIN = 0xFFE8D9B0;
    private static final int GRISE = 0xFFB0A080;
    private static final int TEXTE_ERREUR = 0xFFFF6B5B;
    private static final int TEXTE_OK = 0xFF8FD18F;

    private final PersonnageScreen parent;
    private SkinData skin;
    private boolean fin;
    private String message = "";
    private boolean erreur;
    private boolean occupe;
    private EditBox lien;
    private Button utiliser;
    private int px, py, pw, ph;

    SkinPersoScreen(PersonnageScreen parent, SkinData actuel) {
        super(Component.literal("Skin personnalisé"));
        this.parent = parent;
        this.skin = actuel == null ? SkinData.AUCUN : actuel;
        this.fin = this.skin.fin();
    }

    @Override
    protected void init() {
        pw = Math.min(420, width - 20);
        ph = Math.min(230, height - 20);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        int cx = px + 150;
        int lc = pw - 160;

        String ancienLien = lien != null ? lien.getValue() : "";

        addRenderableWidget(Button.builder(Component.literal("Choisir un fichier PNG…"), b -> choisirFichier())
                .bounds(cx, py + 46, lc, 20).build());

        lien = new EditBox(font, cx, py + 104, lc - 84, 18, Component.literal("Lien"));
        lien.setMaxLength(512);
        lien.setHint(Component.literal("https://…"));
        lien.setValue(ancienLien);
        addRenderableWidget(lien);
        addRenderableWidget(Button.builder(Component.literal("Télécharger"), b -> telecharger())
                .bounds(cx + lc - 80, py + 103, 80, 20).build());

        addRenderableWidget(Button.builder(texteBras(), b -> {
            fin = !fin;
            b.setMessage(texteBras());
            if (!skin.vide()) skin = new SkinData(skin.png(), fin);
            majApercu();
        }).bounds(cx, py + 140, lc, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Retour"), b -> parent.retourSkinPerso(null))
                .bounds(cx, py + ph - 30, 80, 20).build());
        utiliser = addRenderableWidget(Button.builder(Component.literal("⚜ Utiliser ce skin"), b -> parent.retourSkinPerso(skin))
                .bounds(cx + lc - 130, py + ph - 30, 130, 20).build());
        majApercu();
    }

    private Component texteBras() {
        return Component.literal(fin ? "Modèle : bras fins (Alex)" : "Modèle : bras larges (Steve)");
    }

    private void majApercu() {
        if (utiliser != null) utiliser.active = !skin.vide() && !occupe;
        ClientCache.apercuSkin = skin;
        ClientCache.apercu = skin.vide() ? null
                : new Personnage(Personnage.PERSO, Personnage.PERSO, Personnage.PERSO, "", "");
    }

    private void afficher(String m, boolean estErreur) {
        message = m;
        erreur = estErreur;
    }

    private void charge(SkinData s, String origine) {
        skin = s;
        afficher("Skin chargé (" + origine + "). Vérifie l'aperçu puis « Utiliser ce skin ».", false);
        majApercu();
    }

    // --------------------------------------------------------------- fichier

    private void choisirFichier() {
        if (occupe) return;
        if (Util.getPlatform() == Util.OS.OSX) {
            // Sur Mac, la fenêtre de choix bloquerait le jeu : on passe par le glisser-déposer.
            afficher("Sur Mac : glisse ton fichier PNG dans la fenêtre du jeu.", false);
            return;
        }
        occupe = true;
        majApercu();
        afficher("Choisis ton fichier dans la fenêtre qui vient de s'ouvrir…", false);
        Minecraft mc = Minecraft.getInstance();
        Thread t = new Thread(() -> {
            String chemin = null;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer filtres = stack.mallocPointer(1);
                filtres.put(stack.UTF8("*.png"));
                filtres.flip();
                chemin = TinyFileDialogs.tinyfd_openFileDialog("Choisis ton skin (PNG 64×64 à 1024×1024)", null, filtres, "Skin PNG", false);
            } catch (Throwable e) {
                fr.citizen.personnage.CitizenPersonnage.LOGGER.warn("Fenêtre de choix de fichier impossible", e);
            }
            String resultat = chemin;
            mc.execute(() -> {
                occupe = false;
                if (resultat == null || resultat.isBlank()) {
                    afficher("Aucun fichier choisi. Tu peux aussi glisser ton PNG dans la fenêtre du jeu.", false);
                    majApercu();
                } else {
                    chargerFichier(Path.of(resultat));
                }
            });
        }, "Citizen Personnage - choix du skin");
        t.setDaemon(true);
        t.start();
    }

    private void chargerFichier(Path fichier) {
        try {
            charge(SkinFichiers.lireFichier(fichier, fin), fichier.getFileName().toString());
        } catch (SkinFichiers.Erreur e) {
            afficher(e.getMessage(), true);
            majApercu();
        }
    }

    /** Glisser-déposer d'un fichier dans la fenêtre du jeu. */
    @Override
    public void onFilesDrop(List<Path> fichiers) {
        if (!fichiers.isEmpty() && !occupe) chargerFichier(fichiers.get(0));
    }

    // ------------------------------------------------------------------ lien

    private void telecharger() {
        String l = lien.getValue().trim();
        if (l.isEmpty()) {
            afficher("Colle d'abord le lien de ton skin.", true);
            return;
        }
        if (occupe) return;
        occupe = true;
        afficher("Téléchargement…", false);
        majApercu();
        Minecraft mc = Minecraft.getInstance();
        SkinFichiers.telecharger(l).whenComplete((octets, err) -> mc.execute(() -> {
            occupe = false;
            if (err != null) {
                afficher(SkinFichiers.message(err), true);
                majApercu();
                return;
            }
            try {
                charge(SkinFichiers.lire(octets, fin), "lien");
            } catch (SkinFichiers.Erreur e) {
                afficher(e.getMessage(), true);
                majApercu();
            }
        }));
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(px - 2, py - 2, px + pw + 2, py + ph + 2, OR_SOMBRE);
        g.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, OR);
        g.fill(px, py, px + pw, py + ph, PANNEAU);
        g.fill(px, py, px + pw, py + 22, ROUGE);
        g.fill(px, py + 22, px + pw, py + 23, OR);
        g.fill(px + 10, py + 32, px + 140, py + ph - 10, 0xFF241C15);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, "⚜ Skin personnalisé ⚜", px + pw / 2, py + 7, OR);
        int cx = px + 150;
        g.drawString(font, "Depuis un fichier PNG (64×64 à 1024×1024) :", cx, py + 34, PARCHEMIN, false);
        g.drawString(font, "(ou glisse-le dans la fenêtre du jeu)", cx, py + 70, GRISE, false);
        g.drawString(font, "Depuis un lien (NameMC, image…) :", cx, py + 92, PARCHEMIN, false);
        if (!message.isEmpty()) {
            List<net.minecraft.util.FormattedCharSequence> lignes =
                    font.split(Component.literal(message), pw - 160);
            int y = py + 166;
            for (var ligne : lignes) {
                g.drawString(font, ligne, cx, y, erreur ? TEXTE_ERREUR : (skin.vide() ? GRISE : TEXTE_OK), false);
                y += 10;
            }
        }
        if (skin.vide()) {
            g.drawCenteredString(font, "Aucun skin chargé", px + 75, py + ph / 2, GRISE);
        } else if (minecraft != null && minecraft.player != null) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, px + 12, py + 36, px + 138, py + ph - 14,
                    54, 0.0625F, mouseX, mouseY, minecraft.player);
        }
    }

    @Override
    public void onClose() {
        parent.retourSkinPerso(null);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
