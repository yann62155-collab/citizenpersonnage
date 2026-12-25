# Citizen Personnage (`citizenpersonnage`)

Mod NeoForge **21.1.215** (Minecraft 1.21.1, Java 21) pour le serveur RP Citizen.
À installer **sur le serveur ET chez les joueurs** (via Citizen Updater).

## Ce que fait le mod
1. À sa première connexion, le joueur ne peut pas jouer : il est bloqué sur place, invulnérable,
   et un écran opaque (le monde est caché) lui demande de créer son personnage.
2. Il choisit sa **tête**, son **corps** (torse + bras) et ses **jambes** séparément parmi
   **2000 skins médiévaux** inclus dans le mod (tous avec un visage visible, **aucun masque,
   casque ni cagoule**), avec un aperçu 3D, des flèches ±1 / ±10, un numéro à taper et des boutons « Hasard ».
   → 2000 × 2000 × 2000 combinaisons possibles.
3. Ou il choisit **« Mon propre skin »** : il garde le skin de son compte Minecraft.
   Ou **« Skin perso »** : il importe un skin PNG (64×64 jusqu'à 1024×1024 en HD) depuis un **fichier** de son ordinateur
   (bouton « Choisir un fichier PNG… » ou glisser-déposer dans la fenêtre du jeu ; sur Mac, glisser-déposer uniquement)
   ou depuis un **lien** (image directe, ou page NameMC `namemc.com/skin/…`). Modèle bras larges (Steve) ou bras fins (Alex).
4. Il entre son **prénom** et son **nom** (lettres, accents, tiret, apostrophe ; 2 à 20 caractères,
   mêmes règles que le recensement de Citizen Economy). Noms uniques (réglable).
5. Une fois validé : son nom RP s'affiche au-dessus de sa tête et dans le chat, il est
   téléporté au **bureau du recensement** (si un admin l'a défini) et reçoit le message
   l'invitant à se faire recenser.

**Joueurs console (Bedrock, avec Citizen Bedrock sur le serveur)** : la création se fait dans un menu
natif Bedrock (prénom, nom, apparence : mon propre skin / au hasard / numéros), et `/personnage` ouvre
la liste de leurs personnages s'ils ont le droit d'en avoir plusieurs. Les joueurs PC voient le skin choisi ;
sur console, Geyser affiche le skin d'origine de chacun.

Tout le monde voit le skin assemblé des autres joueurs (y compris la tête dans la liste Tab).

## Commandes
Joueurs :
- `/personnage` — rouvre la création (ou affiche ton personnage).
- `/personnage creer <tête> <corps> <jambes> <Prénom> <Nom>` — pour les joueurs sans le mod (console / Bedrock).
- `/personnage aleatoire <Prénom> <Nom>` — skin tiré au hasard.
- `/personnage monskin <Prénom> <Nom>` — garder son propre skin.

Changer l'apparence de son personnage (le prénom et le nom ne changent pas) :
- `/personnage skin` — ouvre l'écran d'apparence (skins du royaume, son propre skin, ou skin perso depuis un fichier ou un lien).
- `/personnage skin lien <lien>` · `/personnage skin lien_bras_fins <lien>` — skin perso depuis un lien (marche aussi sans le mod, ex. console).
- `/personnage skin numeros <tête> <corps> <jambes>` · `/personnage skin monskin`
- Le serveur vérifie chaque skin perso (PNG carré de 64×64 à 1024×1024, 4 Mo max reçus, 2 Mo max une fois réenregistré) et le réenregistre avant de l'envoyer aux autres joueurs.

Plusieurs personnages (staff OP et joueurs autorisés) :
- `/personnage` — ouvre l'écran « Tes personnages » (jouer, nouveau, supprimer).
- `/personnage liste` · `/personnage changer <n>` · `/personnage nouveau` · `/personnage supprimer <n>` · `/personnage annuler`
- À la connexion, un joueur qui a plusieurs personnages choisit avec lequel il entre dans le royaume.
- Le personnage joué est celui que tout le monde voit (skin + nom).
- **Chaque personnage a ses propres données** dans les autres mods Citizen :
  - Citizen Economy 0.1.2+ : compte en banque, entreprises (patron, gérant, employé), demandes,
    **recensement** (donc la ligne de la liste Tab de Citizen Tab), employé de la couronne, factures, notifications ;
  - Citizen Factions 1.5.0+ : faction, grade, demandes d'adhésion, liens avec les dragons ;
  - Citizen Tailleur : tenue portée ;
  - Citizen Métiers : les droits de métier suivent l'entreprise du personnage joué.
  Le personnage joué utilise l'UUID du compte ; les autres sont rangés sous leur propre identifiant.
  Un nouveau personnage repart de zéro et doit se faire recenser.
  - **Inventaire** (armure et main secondaire comprises) et **coffre de l'Ender** : chaque personnage a les siens.
    Au changement, l'objet tenu à la souris et la grille de craft retournent d'abord dans l'inventaire, puis le serveur
    enregistre tout de suite (pas de perte ni de copie d'objets en cas de crash). Un nouveau personnage arrive les mains vides.
    Les personnages créés avant la 1.4.0 : celui qui est joué garde l'inventaire actuel, les autres commencent vides.
- Restent communs au compte : position, XP, OP/admin.
- Supprimer un personnage supprime aussi son inventaire rangé.
- On ne peut pas supprimer le personnage qu'on joue (en jouer un autre d'abord).

Admins (OP niveau 2) :
- `/cperso autoriser <joueur> [max]` — autorise un joueur à avoir plusieurs personnages (3 par défaut).
- `/cperso interdire <joueur>` · `/cperso autorises`
- `/cperso recensement definir` — le bureau du recensement = ta position actuelle.
- `/cperso recensement retirer`
- `/cperso reset <joueurs>` — supprime tous ses personnages et renvoie le joueur à la création.
- `/cperso info <joueur>` — prénom, nom et numéros de skin.
- `/cperso skin <joueurs>` — demande au joueur de changer son skin : il reçoit un message, un clic ouvre la modification (skin perso jusqu'à 1024×1024). Valable 15 minutes, même si la modification du skin est désactivée.
- `/cperso stats`

## Configuration
`world/serverconfig/citizenpersonnage-server.toml` :
- `nomAuDessusDeLaTete` (true) — nom RP au-dessus de la tête et dans le chat.
  Un surnom donné avec Citizen Noms reste prioritaire.
- `nomDansTab` (false) — laissé à Citizen Tab par défaut.
- `nomsUniques` (true)
- `maxPersonnagesStaff` (5) — personnages max pour le staff OP (1 = pas de multi-personnages pour le staff).
- `maxPersonnagesAutorises` (3) — valeur par défaut de `/cperso autoriser`.
- `resolutionMaxSkinPerso` (1024) — taille max des skins perso : 64, 128, 256, 512 ou 1024.
- `modificationSkin` (true) — les joueurs peuvent changer l'apparence de leur personnage (`/personnage skin`). Le staff OP peut toujours.
- `inventaireParPersonnage` (true) — un inventaire et un coffre de l'Ender par personnage.
- `messageRecensement`

## Pour les autres mods Citizen
- `fr.citizen.personnage.api.PersonnageAPI.nom(server, uuid)` → `{prénom, nom}`.
- Sans dépendance : données persistantes du joueur, clé `CitizenPersonnage`
  (personnage joué : `prenom`, `nom`, `tete`, `corps`, `jambes`, `nombre` ; -1 = son propre skin).
- `PersonnageAPI.tous(server, uuid)` → tous les personnages du joueur.
- Sauvegarde : `world/data/citizenpersonnage.dat`.

## Skins
Générés par `tools/gen_skins.py` (Python + Pillow) dans
`src/main/resources/assets/citizenpersonnage/textures/skins/s0001.png … s2000.png`.
Pour en générer plus : `python3 tools/gen_skins.py src/main/resources/assets/citizenpersonnage/textures/skins 3000`.
Aperçu : `docs/apercu_skins.png`.

### Skins HD (jusqu'à 1024×1024)
- Tailles acceptées : 64×64, 128×128, 256×256, 512×512 et 1024×1024 (même disposition qu'un skin
  Minecraft classique, en plus grand).
- **Ajouter des skins au catalogue** : déposer les PNG à la suite dans le dossier des skins
  (`s2001.png`, `s2002.png`…) puis recompiler. Le mod compte les fichiers lui-même au démarrage.
- **Remplacer un skin** : remplacer le fichier du même numéro (ou le fournir dans un pack de ressources).
- Tête, corps et jambes peuvent venir de skins de tailles différentes : le skin final prend la plus grande
  taille, les parties plus petites sont agrandies sans flou.
- Un PNG 1024×1024 pèse beaucoup plus lourd qu'un 64×64 : garder un nombre raisonnable de skins HD
  dans le catalogue pour que le .jar reste léger à télécharger.
- Skins perso (fichier ou lien) : jusqu'à 1024×1024, réglable avec `resolutionMaxSkinPerso` dans la config serveur.
- Les joueurs console voient toujours les skins d'origine (limite de Geyser).

## Compilation
GitHub Actions (`.github/workflows/build.yml`) : le .jar est publié en Release à chaque push sur `main`.
