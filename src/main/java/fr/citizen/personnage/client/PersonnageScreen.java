package fr.citizen.personnage.client;

import fr.citizen.personnage.SkinCatalog;
import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.SkinData;
import fr.citizen.personnage.network.Network;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Écran de création de personnage (impossible à fermer tant que le personnage n'est pas validé),
 * aussi utilisé pour modifier l'apparence du personnage joué (/personnage skin).
 * Apparence : skins du royaume (tête, corps, jambes), son propre skin Minecraft,
 * ou un skin personnalisé depuis un fichier PNG ou un lien.
 */
public class PersonnageScreen extends Screen {
    // Thème Citizen : noir, or ancien, rouge sombre, parchemin.
    private static final int FOND = 0xFF0E0B09;
    private static final int PANNEAU = 0xF01A1410;
    private static final int OR = 0xFFC9A54E;
    private static final int OR_SOMBRE = 0xFF7A6230;
    private static final int ROUGE = 0xFF6B1A1A;
    private static final int PARCHEMIN = 0xFFE8D9B0;
    private static final int GRISE = 0xFF8A7A5A;
    private static final int TEXTE_ERREUR = 0xFFFF6B5B;

    private static final String[] PARTIES = {"Tête", "Corps", "Jambes"};

    enum Apparence { CATALOGUE, MON_SKIN, PERSO }

    private final Random random = new Random();
    private final int[] choix = new int[3];
    private final EditBox[] numeros = new EditBox[3];
    @Nullable private EditBox prenom;
    @Nullable private EditBox nom;
    private String erreur;
    private boolean majInterne;
    private Apparence apparence = Apparence.CATALOGUE;
    /** Skin personnalisé chargé (fichier ou lien). */
    private SkinData skinPerso = SkinData.AUCUN;
    private final List<AbstractWidget> controlesSkins = new ArrayList<>();

    private int px, py, pw, ph; // panneau

    /** Vrai pour un personnage supplémentaire ou une modification : l'écran peut être fermé. */
    private final boolean annulable;
    /** Personnage modifié (null = création). */
    @Nullable private final Personnage existant;

    /** Création d'un personnage. */
    public PersonnageScreen(String erreur, boolean annulable) {
        super(Component.literal("Création de personnage"));
        this.erreur = erreur == null ? "" : erreur;
        this.annulable = annulable;
        this.existant = null;
        for (int i = 0; i < 3; i++) choix[i] = random.nextInt(SkinCatalog.COUNT);
    }

    /** Modification de l'apparence du personnage joué. */
    public PersonnageScreen(Personnage actuel, SkinData skin, String erreur) {
        super(Component.literal("Apparence du personnage"));
        this.erreur = erreur == null ? "" : erreur;
        this.annulable = true;
        this.existant = actuel;
        if (actuel.monSkin()) {
            apparence = Apparence.MON_SKIN;
        } else if (actuel.perso()) {
            apparence = Apparence.PERSO;
            skinPerso = skin == null ? SkinData.AUCUN : skin;
        }
        boolean catalogue = apparence == Apparence.CATALOGUE;
        choix[0] = catalogue ? actuel.tete() : random.nextInt(SkinCatalog.COUNT);
        choix[1] = catalogue ? actuel.corps() : random.nextInt(SkinCatalog.COUNT);
        choix[2] = catalogue ? actuel.jambes() : random.nextInt(SkinCatalog.COUNT);
    }

    public boolean modification() {
        return existant != null;
    }

    @Override
    protected void init() {
        pw = Math.min(440, width - 20);
        ph = Math.min(250, height - 20);
        px = (width - pw) / 2;
        py = (height - ph) / 2;

        int cx = px + 150;          // début de la colonne des réglages
        int y = py + 34;

        controlesSkins.clear();
        String ancienPrenom = prenom != null ? prenom.getValue() : "";
        String ancienNom = nom != null ? nom.getValue() : "";

        for (int i = 0; i < 3; i++) {
            final int partie = i;
            int ly = y + i * 34 + 11;
            controle(Button.builder(Component.literal("«"), b -> decaler(partie, -10))
                    .bounds(cx, ly, 20, 20).build());
            controle(Button.builder(Component.literal("‹"), b -> decaler(partie, -1))
                    .bounds(cx + 22, ly, 20, 20).build());
            EditBox box = new EditBox(font, cx + 46, ly + 1, 44, 18, Component.literal(PARTIES[i]));
            box.setMaxLength(4);
            box.setFilter(s -> s.matches("\\d{0,4}"));
            box.setResponder(s -> saisieNumero(partie, s));
            numeros[i] = box;
            controle(box);
            controle(Button.builder(Component.literal("›"), b -> decaler(partie, 1))
                    .bounds(cx + 94, ly, 20, 20).build());
            controle(Button.builder(Component.literal("»"), b -> decaler(partie, 10))
                    .bounds(cx + 116, ly, 20, 20).build());
            controle(Button.builder(Component.literal("Hasard"), b -> {
                choix[partie] = random.nextInt(SkinCatalog.COUNT);
                majAffichage();
            }).bounds(cx + 140, ly, 50, 20).build());
        }

        if (existant == null) {
            int ny = y + 3 * 34 + 14;
            prenom = new EditBox(font, cx, ny, 130, 18, Component.literal("Prénom"));
            prenom.setMaxLength(20);
            prenom.setHint(Component.literal("Prénom"));
            prenom.setValue(ancienPrenom);
            addRenderableWidget(prenom);

            nom = new EditBox(font, cx + 136, ny, 130, 18, Component.literal("Nom"));
            nom.setMaxLength(20);
            nom.setHint(Component.literal("Nom de famille"));
            nom.setValue(ancienNom);
            addRenderableWidget(nom);
        }

        int by = py + ph - 30;
        controle(Button.builder(Component.literal("Tout au hasard"), b -> {
            for (int i = 0; i < 3; i++) choix[i] = random.nextInt(SkinCatalog.COUNT);
            majAffichage();
        }).bounds(cx, by, 110, 20).build());

        // Apparence : skins du royaume → mon propre skin → skin perso (fichier ou lien).
        addRenderableWidget(Button.builder(texteApparence(), b -> {
            apparence = Apparence.values()[(apparence.ordinal() + 1) % Apparence.values().length];
            if (apparence == Apparence.PERSO && skinPerso.vide()) {
                ouvrirSkinPerso();
                return;
            }
            b.setMessage(texteApparence());
            majAffichage();
        }).bounds(px + 10, py + ph - 54, 130, 20).build());
        Button fichier = addRenderableWidget(Button.builder(Component.literal("Fichier ou lien…"), b -> ouvrirSkinPerso())
                .bounds(px + 10, py + ph - 30, 130, 20).build());
        fichier.active = apparence == Apparence.PERSO;

        if (annulable) {
            addRenderableWidget(Button.builder(Component.literal("✕"), b -> onClose())
                    .bounds(px + pw - 20, py + 3, 16, 16).build());
        }
        addRenderableWidget(Button.builder(Component.literal(existant == null ? "⚜ Valider mon personnage" : "⚜ Enregistrer"),
                b -> valider()).bounds(cx + 116, by, 150, 20).build());

        if (prenom != null) setInitialFocus(prenom);
        majAffichage();
    }

    private <T extends AbstractWidget> T controle(T w) {
        controlesSkins.add(w);
        return addRenderableWidget(w);
    }

    private Component texteApparence() {
        return Component.literal(switch (apparence) {
            case CATALOGUE -> "Skins du royaume";
            case MON_SKIN -> "Mon propre skin";
            case PERSO -> "Skin perso";
        } + "  »");
    }

    private void ouvrirSkinPerso() {
        if (minecraft != null) minecraft.setScreen(new SkinPersoScreen(this, skinPerso));
    }

    /** Retour de l'écran « fichier ou lien » : null = annulé. */
    void retourSkinPerso(@Nullable SkinData skin) {
        if (skin != null && !skin.vide()) {
            skinPerso = skin;
            apparence = Apparence.PERSO;
            erreur = "";
        } else if (skinPerso.vide() && apparence == Apparence.PERSO) {
            apparence = Apparence.CATALOGUE;
        }
        if (minecraft != null) minecraft.setScreen(this);
    }

    private void decaler(int partie, int delta) {
        int n = SkinCatalog.COUNT;
        choix[partie] = ((choix[partie] + delta) % n + n) % n;
        majAffichage();
    }

    private void saisieNumero(int partie, String s) {
        if (majInterne || s.isEmpty()) return;
        try {
            int v = Integer.parseInt(s);
            if (v >= 1 && v <= SkinCatalog.COUNT) {
                choix[partie] = v - 1;
                majApercu();
            }
        } catch (NumberFormatException ignored) {
        }
    }

    private void majAffichage() {
        majInterne = true;
        for (int i = 0; i < 3; i++) {
            if (numeros[i] != null) numeros[i].setValue(Integer.toString(choix[i] + 1));
        }
        majInterne = false;
        majApercu();
    }

    private void majApercu() {
        for (var w : controlesSkins) w.active = apparence == Apparence.CATALOGUE;
        ClientCache.apercuSkin = skinPerso;
        ClientCache.apercu = switch (apparence) {
            case MON_SKIN -> new Personnage(Personnage.MON_SKIN, Personnage.MON_SKIN, Personnage.MON_SKIN, "", "");
            case PERSO -> new Personnage(Personnage.PERSO, Personnage.PERSO, Personnage.PERSO, "", "");
            case CATALOGUE -> new Personnage(choix[0], choix[1], choix[2], "", "");
        };
    }

    private void valider() {
        int t, c, j;
        switch (apparence) {
            case MON_SKIN -> t = c = j = Personnage.MON_SKIN;
            case PERSO -> t = c = j = Personnage.PERSO;
            default -> {
                t = choix[0];
                c = choix[1];
                j = choix[2];
            }
        }
        if (apparence == Apparence.PERSO && skinPerso.vide()) {
            erreur = "Choisis d'abord un fichier ou un lien pour ton skin.";
            return;
        }
        SkinData skin = apparence == Apparence.PERSO ? skinPerso : SkinData.AUCUN;
        if (existant != null) {
            erreur = "Enregistrement…";
            PacketDistributor.sendToServer(new Network.Modifier(existant.avecSkin(t, c, j), skin));
            return;
        }
        Personnage p = new Personnage(t, c, j,
                Personnage.capitaliser(prenom.getValue()), Personnage.capitaliser(nom.getValue()));
        String e = p.verifier();
        if (e != null) {
            erreur = e;
            return;
        }
        erreur = "Validation en cours…";
        PacketDistributor.sendToServer(new Network.Creer(p, skin));
    }

    public void afficherErreur(String e) {
        this.erreur = e == null ? "" : e;
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (existant != null) {
            super.renderBackground(g, mouseX, mouseY, partialTick);
        } else {
            // Fond opaque : le monde reste caché tant que le personnage n'existe pas.
            g.fill(0, 0, width, height, FOND);
        }
        // Cadre doré
        g.fill(px - 2, py - 2, px + pw + 2, py + ph + 2, OR_SOMBRE);
        g.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, OR);
        g.fill(px, py, px + pw, py + ph, PANNEAU);
        // Bandeau de titre
        g.fill(px, py, px + pw, py + 22, ROUGE);
        g.fill(px, py + 22, px + pw, py + 23, OR);
        // Zone d'aperçu
        g.fill(px + 10, py + 32, px + 140, py + ph - 60, 0xFF241C15);
        g.fill(px + 10, py + ph - 61, px + 140, py + ph - 60, OR_SOMBRE);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        String titre = existant != null ? "⚜ Apparence de " + existant.nomComplet() + " ⚜"
                : annulable ? "⚜ Nouveau personnage ⚜" : "⚜ Création de ton personnage ⚜";
        g.drawCenteredString(font, titre, px + pw / 2, py + 7, OR);

        int cx = px + 150;
        int y = py + 34;
        for (int i = 0; i < 3; i++) {
            String detail = switch (apparence) {
                case MON_SKIN -> "  (ton skin Minecraft)";
                case PERSO -> "  (skin perso)";
                case CATALOGUE -> "  (" + (choix[i] + 1) + " / " + SkinCatalog.COUNT + ")";
            };
            g.drawString(font, PARTIES[i] + detail, cx, y + i * 34,
                    apparence == Apparence.CATALOGUE ? PARCHEMIN : GRISE, false);
        }
        if (existant == null) {
            g.drawString(font, "Ton prénom et ton nom dans le royaume", cx, y + 3 * 34 + 3, PARCHEMIN, false);
            if (!annulable) {
                g.drawString(font, "Ensuite : rends-toi au bureau du recensement.", cx, py + ph - 44, 0xFFB0A080, false);
            }
        } else {
            g.drawString(font, "Ton nom ne change pas : " + existant.nomComplet(), cx, y + 3 * 34 + 3, GRISE, false);
        }

        if (!erreur.isEmpty()) {
            boolean info = erreur.startsWith("Validation") || erreur.startsWith("Enregistrement");
            g.drawString(font, erreur, cx, py + ph - 56, info ? OR : TEXTE_ERREUR, false);
        }

        if (minecraft != null && minecraft.player != null) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, px + 12, py + 36, px + 138, py + ph - 76,
                    50, 0.0625F, mouseX, mouseY, minecraft.player);
        }
        g.drawCenteredString(font, "Aperçu", px + 75, py + ph - 72, OR_SOMBRE);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return annulable;
    }

    @Override
    public void onClose() {
        if (!annulable) return;
        if (existant == null) PacketDistributor.sendToServer(Network.AnnulerCreation.INSTANCE);
        ClientHooks.ecranFerme();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
