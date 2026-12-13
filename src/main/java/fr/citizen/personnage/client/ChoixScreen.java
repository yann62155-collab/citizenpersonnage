package fr.citizen.personnage.client;

import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.SkinData;
import fr.citizen.personnage.network.Network;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * Choix du personnage (staff et joueurs autorisés à en avoir plusieurs) :
 * jouer un personnage, en créer un nouveau, en supprimer un.
 */
public class ChoixScreen extends Screen {
    private static final int FOND = 0xFF0E0B09;
    private static final int PANNEAU = 0xF01A1410;
    private static final int OR = 0xFFC9A54E;
    private static final int OR_SOMBRE = 0xFF7A6230;
    private static final int ROUGE = 0xFF6B1A1A;
    private static final int PARCHEMIN = 0xFFE8D9B0;
    private static final int PAR_PAGE = 6;

    private List<Personnage> liste;
    private List<SkinData> skins;
    private int actif;
    private int max;
    private boolean obligatoire;
    private String message;

    private int selection;
    private int page;
    private boolean confirmerSuppression;
    private int px, py, pw, ph;

    public ChoixScreen(Network.OuvrirChoix p) {
        super(Component.literal("Choix du personnage"));
        appliquer(p);
        selection = actif;
        page = selection / PAR_PAGE;
    }

    private void appliquer(Network.OuvrirChoix p) {
        liste = p.liste();
        skins = p.skins();
        actif = p.actif();
        max = p.max();
        obligatoire = p.obligatoire();
        message = p.message() == null ? "" : p.message();
    }

    /** Nouvelle liste envoyée par le serveur (après une suppression ou une erreur). */
    public void mettreAJour(Network.OuvrirChoix p) {
        appliquer(p);
        if (selection >= liste.size()) selection = actif;
        confirmerSuppression = false;
        rebuildWidgets();
    }

    @Override
    protected void init() {
        pw = Math.min(400, width - 20);
        ph = Math.min(240, height - 20);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        int cx = px + 150;
        int largeur = pw - 160;

        int pages = Math.max(1, (liste.size() + PAR_PAGE - 1) / PAR_PAGE);
        page = Math.min(page, pages - 1);
        int debut = page * PAR_PAGE;
        for (int i = debut; i < Math.min(liste.size(), debut + PAR_PAGE); i++) {
            final int index = i;
            Personnage p = liste.get(i);
            String texte = (i == selection ? "▶ " : "") + (i + 1) + ". " + p.nomComplet() + (i == actif ? "  ✔" : "");
            Button b = Button.builder(Component.literal(texte), btn -> {
                selection = index;
                confirmerSuppression = false;
                rebuildWidgets();
            }).bounds(cx, py + 32 + (i - debut) * 22, largeur, 20).build();
            addRenderableWidget(b);
        }
        if (pages > 1) {
            addRenderableWidget(Button.builder(Component.literal("‹"), b -> {
                page = (page - 1 + pages) % pages;
                rebuildWidgets();
            }).bounds(cx, py + 32 + PAR_PAGE * 22, 20, 18).build());
            addRenderableWidget(Button.builder(Component.literal("›"), b -> {
                page = (page + 1) % pages;
                rebuildWidgets();
            }).bounds(cx + largeur - 20, py + 32 + PAR_PAGE * 22, 20, 18).build());
        }

        int by = py + ph - 28;
        int l3 = (largeur - 8) / 3;
        addRenderableWidget(Button.builder(Component.literal("⚜ Jouer"), b -> envoyer(Network.ActionChoix.JOUER, selection))
                .bounds(cx, by, l3, 20).build());
        Button nouveau = addRenderableWidget(Button.builder(Component.literal("Nouveau (" + liste.size() + "/" + max + ")"),
                b -> envoyer(Network.ActionChoix.NOUVEAU, 0)).bounds(cx + l3 + 4, by, l3, 20).build());
        nouveau.active = liste.size() < max;
        Button supprimer = addRenderableWidget(Button.builder(
                Component.literal(confirmerSuppression ? "Confirmer ?" : "Supprimer"), b -> {
                    if (!confirmerSuppression) {
                        confirmerSuppression = true;
                        rebuildWidgets();
                    } else {
                        envoyer(Network.ActionChoix.SUPPRIMER, selection);
                    }
                }).bounds(cx + 2 * (l3 + 4), by, l3, 20).build());
        supprimer.active = liste.size() > 1 && selection != actif;

        if (!obligatoire) {
            addRenderableWidget(Button.builder(Component.literal("✕"), b -> onClose())
                    .bounds(px + pw - 20, py + 3, 16, 16).build());
        }
        majApercu();
    }

    private void envoyer(int action, int index) {
        PacketDistributor.sendToServer(new Network.ActionChoix(action, index));
    }

    private void majApercu() {
        if (selection >= 0 && selection < liste.size()) {
            ClientCache.apercuSkin = selection < skins.size() ? skins.get(selection) : SkinData.AUCUN;
            ClientCache.apercu = liste.get(selection);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (obligatoire) {
            g.fill(0, 0, width, height, FOND);
        } else {
            super.renderBackground(g, mouseX, mouseY, partialTick);
        }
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
        g.drawCenteredString(font, "⚜ Tes personnages ⚜", px + pw / 2, py + 7, OR);

        if (selection >= 0 && selection < liste.size()) {
            Personnage p = liste.get(selection);
            g.drawCenteredString(font, p.nomComplet(), px + 75, py + ph - 34, PARCHEMIN);
            g.drawCenteredString(font, p.monSkin() ? "son propre skin" : p.perso() ? "skin personnalisé" : "skin " + (p.tete() + 1) + "/" + (p.corps() + 1) + "/" + (p.jambes() + 1),
                    px + 75, py + ph - 22, OR_SOMBRE);
        }
        if (minecraft != null && minecraft.player != null) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, px + 12, py + 36, px + 138, py + ph - 40,
                    54, 0.0625F, mouseX, mouseY, minecraft.player);
        }
        if (!message.isEmpty()) {
            g.drawString(font, message, px + 150, py + ph - 42, 0xFFFF9B7B, false);
        } else if (obligatoire) {
            g.drawString(font, "Avec qui entres-tu dans le royaume ?", px + 150, py + ph - 42, PARCHEMIN, false);
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return !obligatoire;
    }

    @Override
    public void onClose() {
        if (obligatoire) return;
        envoyer(Network.ActionChoix.FERMER, 0);
        ClientHooks.ecranFerme();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
