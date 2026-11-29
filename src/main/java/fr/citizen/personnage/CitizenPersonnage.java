package fr.citizen.personnage;

import fr.citizen.personnage.network.Network;
import fr.citizen.personnage.server.ServerEvents;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Citizen Personnage : création de personnage obligatoire avant d'entrer dans le monde
 * (tête, corps, jambes parmi {@link SkinCatalog#COUNT} skins + prénom et nom),
 * puis envoi vers le bureau du recensement.
 */
@Mod(CitizenPersonnage.MODID)
public class CitizenPersonnage {
    public static final String MODID = "citizenpersonnage";
    public static final Logger LOGGER = LoggerFactory.getLogger("Citizen Personnage");

    public CitizenPersonnage(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, Config.SPEC);
        modBus.addListener(Network::register);
        NeoForge.EVENT_BUS.register(ServerEvents.class);
        LOGGER.info("Citizen Personnage chargé : {} skins disponibles", SkinCatalog.COUNT);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
}
