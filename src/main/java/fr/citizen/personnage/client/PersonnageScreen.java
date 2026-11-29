package fr.citizen.personnage.client;

import fr.citizen.personnage.SkinCatalog;
import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.network.Network;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Random;

/**
 * Écran de création de personnage (impossible à fermer tant que le personnage n'est pas validé).
 * Le joueur choisit sa tête, son corps et ses jambes parmi les skins du mod, puis son prénom et son nom.
 */
public class PersonnageScreen extends Screen {
    // Thème Citizen : noir, or ancien, rouge sombre, parchemin.
    private static final int FOND = 0xFF0E0B09;
    private static final int PANNEAU = 0xF01A1410;
    private static final int OR = 0xFFC9A54E;
    private static final int OR_SOMBRE = 0xFF7A6230;
    private static final int ROUGE = 0xFF6B1A1A;
    private static final int PARCHEMIN = 0xFFE8D9B0;
    private static final int TEXTE_ERREUR = 0xFFFF6B5B;

    private static final String[] PARTIES = {"Tête", "Corps", "Jambes"};

    private final Random random = new Random();
    private final int[] choix = new int[3];
    private final EditBox[] numeros = new EditBox[3];
    private EditBox prenom;
    private EditBox nom;
    private String erreur;
    private boolean majInterne;
    /** Vrai : le joueur garde le skin de son compte Minecraft au lieu des skins du mod. */
    private boolean monSkin;
    private Button boutonMonSkin;
    private final java.util.List<net.minecraft.client.gui.components.AbstractWidget> controlesSkins = new java.util.ArrayList<>();

    private int px, py, pw, ph; // panneau

    /** Vrai pour un personnage supplémentaire (staff / joueur autorisé) : l'écran peut être fermé. */
    private final boolean annulable;

    public PersonnageScreen(String erreur, boolean annulable) {
        super(Component.literal("Création de personnage"));
        this.erreur = erreur == null ? "" : erreur;
        this.annulable = annulable;
        for (int i = 0; i < 3; i++) choix[i] = random.nextInt(SkinCatalog.COUNT);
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

        int by = py + ph - 30;
        controle(Button.builder(Component.literal("Tout au hasard"), b -> {
            for (int i = 0; i < 3; i++) choix[i] = random.nextInt(SkinCatalog.COUNT);
            majAffichage();
        }).bounds(cx, by, 110, 20).build());

        // Option : garder son propre skin Minecraft (celui du compte) au lieu des skins du mod.
        boutonMonSkin = addRenderableWidget(Button.builder(texteMonSkin(), b -> {
            monSkin = !monSkin;
            b.setMessage(texteMonSkin());
            majAffichage();
        }).bounds(px + 10, py + ph - 30, 130, 20).build());
        if (annulable) {
            addRenderableWidget(Button.builder(Component.literal("✕"), b -> onClose())
                    .bounds(px + pw - 20, py + 3, 16, 16).build());
        }
        addRenderableWidget(Button.builder(Component.literal("⚜ Valider mon personnage"), b -> valider())
                .bounds(cx + 116, by, 150, 20).build());

        setInitialFocus(prenom);
        majAffichage();
    }

    private <T extends net.minecraft.client.gui.components.AbstractWidget> T controle(T w) {
        controlesSkins.add(w);
        return addRenderableWidget(w);
    }

    private Component texteMonSkin() {
        return Component.literal(monSkin ? "☑ Mon propre skin" : "☐ Mon propre skin");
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
        for (var w : controlesSkins) w.active = !monSkin;
        ClientCache.apercu = monSkin
                ? new Personnage(Personnage.MON_SKIN, Personnage.MON_SKIN, Personnage.MON_SKIN, "", "")
                : new Personnage(choix[0], choix[1], choix[2], "", "");
    }

    private void valider() {
        int t = monSkin ? Personnage.MON_SKIN : choix[0];
        int c = monSkin ? Personnage.MON_SKIN : choix[1];
        int j = monSkin ? Personnage.MON_SKIN : choix[2];
        Personnage p = new Personnage(t, c, j,
                Personnage.capitaliser(prenom.getValue()), Personnage.capitaliser(nom.getValue()));
        String e = p.verifier();
        if (e != null) {
            erreur = e;
            return;
        }
        erreur = "Validation en cours…";
        PacketDistributor.sendToServer(new Network.Creer(p));
    }

    public void afficherErreur(String e) {
        this.erreur = e == null ? "" : e;
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Fond opaque : le monde reste caché tant que le personnage n'existe pas.
        g.fill(0, 0, width, height, FOND);
        // Cadre doré
        g.fill(px - 2, py - 2, px + pw + 2, py + ph + 2, OR_SOMBRE);
        g.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, OR);
        g.fill(px, py, px + pw, py + ph, PANNEAU);
        // Bandeau de titre
        g.fill(px, py, px + pw, py + 22, ROUGE);
        g.fill(px, py + 22, px + pw, py + 23, OR);
        // Zone d'aperçu
        g.fill(px + 10, py + 32, px + 140, py + ph - 36, 0xFF241C15);
        g.fill(px + 10, py + ph - 37, px + 140, py + ph - 36, OR_SOMBRE);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        g.drawCenteredString(font, annulable ? "⚜ Nouveau personnage ⚜" : "⚜ Création de ton personnage ⚜", px + pw / 2, py + 7, OR);

        int cx = px + 150;
        int y = py + 34;
        for (int i = 0; i < 3; i++) {
            g.drawString(font, PARTIES[i] + (monSkin ? "  (ton skin Minecraft)" : "  (" + (choix[i] + 1) + " / " + SkinCatalog.COUNT + ")"),
                    cx, y + i * 34, monSkin ? 0xFF8A7A5A : PARCHEMIN, false);
        }
        g.drawString(font, "Ton prénom et ton nom dans le royaume", cx, y + 3 * 34 + 3, PARCHEMIN, false);
        if (!annulable) {
            g.drawString(font, "Ensuite : rends-toi au bureau du recensement.", cx, py + ph - 44, 0xFFB0A080, false);
        }

        if (!erreur.isEmpty()) {
            g.drawString(font, erreur, cx, py + ph - 56, erreur.startsWith("Validation") ? OR : TEXTE_ERREUR, false);
        }

        if (minecraft != null && minecraft.player != null) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, px + 12, py + 36, px + 138, py + ph - 52,
                    56, 0.0625F, mouseX, mouseY, minecraft.player);
        }
        g.drawCenteredString(font, "Aperçu", px + 75, py + ph - 48, OR_SOMBRE);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return annulable;
    }

    @Override
    public void onClose() {
        if (!annulable) return;
        PacketDistributor.sendToServer(Network.AnnulerCreation.INSTANCE);
        ClientHooks.ecranFerme();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

}
