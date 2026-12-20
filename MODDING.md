# Modding Echoes of the Heir

Echoes of the Heir supports **Lua mods** via [LuaJ](https://github.com/luaj/luaj). Drop a mod folder
into `/mods` next to the game and it loads automatically at startup. With no `/mods` folder (or an
empty one) the game runs exactly as shipped — modding never changes vanilla behaviour.

Mods can add content and hook the game with **full reflection** over the gameplay classes (entities,
the game panel, AI, tiles, objects). What they **cannot** touch is the account/login system, the
multiplayer and save servers, the encrypted saves, and the cryptographic keys. Those are sealed.

---

## Quick start

```
mods/
  mymod/
    mod.json      <- manifest (id, name, version, entry)
    main.lua      <- your script (the "entry")
    sprites/      <- optional: your own art, referenced by path
    data/         <- created automatically for ModStorage saves (local only)
```

`mod.json`:
```json
{ "id": "mymod", "name": "My Mod", "version": "1.0", "entry": "main.lua" }
```

`main.lua`:
```lua
local Mod = import("ModApi")
Mod.registerMonster{ id = "frost_wisp", name = "Frost Wisp", maxLife = 12, aiBehavior = "ranged_archer" }
Mod.on("update", function(gp) --[[ runs every tick ]] end)
```

A complete, runnable reference mod ships in [`mods/example/`](mods/example/). Start there.

---

## The API

Everything is reached through `import(name)`.

### `import("ModApi")` — the curated high-level API

| Call | What it does |
|---|---|
| `Mod.registerMonster{ ... }` | Add/override a monster. Same fields as `res/data/monsters.json`. Needs an `id`. |
| `Mod.registerItem{ ... }` | Add/override an item (fields as `res/data/items.json`). |
| `Mod.registerNpc{ ... }` | Add/override an NPC (fields as `res/data/npcs.json`). |
| `Mod.registerAI(name, fn)` | Register a named custom AI behaviour (referenced by a monster's `aiBehavior`). |
| `Mod.on(event, fn)` | Register an event callback (see events below). |
| `Mod.setTileDimensions(px)` | Set the world tile size (8–256). Only effective if called at load time, before the world is built. |
| `Mod.modDir()` | Your mod's folder path, for building sprite paths. |
| `Mod.log(msg)` | Print an attributable line to the game log. |

#### Monster attacks

Without an `attackStyle` a monster hurts whoever touches it. With one it is only dangerous while it strikes,
and it can be dodged. Monsters with `aiBehavior` `melee_chase` or `pack_hunter` use it. Times are in ticks
(60 = 1 second), distances in pixels for 64 px tiles; everything but `attackStyle` has a default.

| Field | Meaning |
|---|---|
| `attackStyle` | `burst` (all around it), `breath` (straight ahead) or `lunge` (a leap) |
| `attackWindup`, `attackActive`, `attackRest`, `attackPause` | how long it winds up, hurts, recovers, and waits before the next one |
| `attackRange`, `attackReach`, `attackSpeed` | how near it starts, how far it hits (burst, breath), how fast it leaps |
| `attackSteady` | `true`: only a heavy blow interrupts it |
| `attackStubborn` | `true`: hits do not hold its next attack back, and it can be interrupted only every 6 seconds. For strong ones |
| `attackAgain` | how many more strikes follow at once, with only a short warning |
| `attackSlows` | ticks that a hit slows the player down |
| `attackSheet`, `attackFrames`, `attackStrikeFrame`, `attackRestFrame`, `attackScale`, `attackOffsetY` | its pictures, and the frames (from 0) where the strike and the recovery begin |
| `hurtSheet` + `hurtFrames`, `deathSheet` + `deathFrames` | pictures for being hit and dying |
| `poseRows` | order of the rows in those sheets, e.g. `"down,up,left,right"` |

Any monster can have a `hitSound`, what a blow on it sounds like: `splat`, `metal`, `wood`, `ice` or `ghost`. The sounds
are the files in `res/sound/combat`, replace them with your own `.wav` under the same name.

`drop` is an item id that it leaves behind, with `dropChance` (0 to 1; always if left out). `calls` is a monster that comes to
help once, at half of its life, and `callsCount` how many come (2). A monster with `questOnly` = `true` can stand on a map, but is
only there while a quest wants it dead. In the map editor you always see it, and after closing the editor until the map is entered again.

#### Weapon traits

For items of type `sword`, all optional: `swingSpeed`, `swingReach` and `swingWalk` (walking speed while
swinging) in percent; `piercing` (heavy hits ignore armour), `staggers` (every hit stops an attack),
`burning` (sets monsters on fire) and `shadowStrike` (a shadow repeats the third hit, the dash attack and the spin),
each `true` or left out. The weapon's picture is 32x32 and points to the upper right.
`dashAttack` is what an attack out of a dash does: `cut` (through everybody, the usual one), `stab` (two quick stabs),
`slam` (a jump that hits all around), `fire` (leaves burning ground) or `shadowStep` (appears behind the nearest monster).

#### People

Optional fields of an NPC: `greetings` (a list of short lines, said when the player walks past), `reactions`, `lightRadius`
in tiles (2 if left out, 0 for no light) and `lightColor` such as `"#FFC878"`. Without a `portrait` the
dialogue shows the NPC's own picture. The marks over their heads follow from the quests.

`reactions` are lines for special moments, for example `"reactions": { "night": ["Good night!"], "hurt": ["You need rest."] }`:
`hurt` (the player has 40% life or less), `withered_tree` and `phantom` (that boss is beaten, said once), `night` and
`rain` (outdoors), and `swing` (the player swings a weapon next to them and there is no monster around).

`chat` is small talk: `"chat": [{"say": ["First box.", "Second box."], "after": "a_quest"}, ...]`. It is said when there is nothing
about a quest to say, first what was not heard yet. Every entry can have conditions: `after`, `during` and `before` (a quest),
`boss` (that one is beaten), `memory` (the player has it), `time` (`night`) and `weather` (`rain`).

A shop can open later, with `"afterQuest": "a_quest"` inside `shop`. An item in it can have `"needs": "iron_ore:3, ink_heart:2"`:
materials that are paid besides the coins. Such a thing can be made once.
`"buys": "river_perch:3, old_boot:1"` inside `shop` says what the vendor pays for things they do not sell, or an exact
price for something they do; 0 means they never take it.

`"gift": "fishing_rod"` is handed over once, the first time the player talks to them, with the dialogue named `gift`.

#### Minigames

An NPC with `"game": "dice"` offers that game after their small talk, never in the middle of a quest. `gameAsk` is the question,
`gameYes` the answer that starts it (default `Play`), `gameTired` what they say after five rounds. They want to play again when
day or night begins, or after four minutes. `"game": "board"` opens the wish board instead (see below).

Fishing needs nobody: the player needs a `fishing_rod`, and looks at water from the shore (key `fish` in `keybindings.json`, G;
the talk button on a controller). What bites is in `fish.json`, for each map by its id. A map that is not in it has no fish.

| Field of a fish | Meaning |
|---|---|
| `id` | an item in `items.json`, with the picture `res/fish/<id>.png`, 32x32 |
| `chance`, `rainChance` | how often, compared with the others; the second one while it rains |
| `rarity` | `common`, `uncommon`, `rare` or `legendary`: the ribbon on the catch card. A far throw makes rare and legendary ones come more often |
| `strength` | 1 (easy) to 5: how long the fight takes and how often it leaps |
| `from`, `to` | its weight in kg. The top fifth of that range is a trophy |
| `time`, `weather` | only then: `night` or `day`, `rain` or `dry` |

`perMap` is how many one can catch before the water is quiet for a while (8). `junk` is what else hangs on the hook, everywhere;
for `coins` there, `from` and `to` are coins, not kg.
An item of type `consumable` with `"heals": 3` can be eaten.

Records are in the journal and in the save. Nothing of this is there in multiplayer. `betting=Off` as a line in `config.txt`
lets people play without coins. Some stores give a game with betting a higher age rating, even if the coins are not real.

#### The wish board

`board.json` holds small wishes of the villagers. Four are pinned at a time (`slips`), the player carries three at most. A new slip
comes after a hand-in only when day or night begins, or after four minutes. Each person whose wish came true is painted into
"The village portrait"; `portrait` gives a reward at a number of painted people (`coins`, `skillPoints`, `item`).

| Field of a wish | Meaning |
|---|---|
| `id` | its name in the save, never change it once people play |
| `from` | the NPC id who wishes it: their face and name are on the slip |
| `title`, `text` | the slip: a short title (two lines at most), a text of three short lines |
| `bring` + `count` | items given at the board, they leave the bag |
| `catch` + `count` | a fish id, `any`, `rare` (rare or legendary) or `trophy`; with `kg` only that heavy or heavier |
| `kill` + `count` | monster ids, several with `\|` |
| `win` + `count` | a game id, e.g. `dice` |
| `coins` | the reward |
| `after` | shown only after this many wishes came true |

A wish nobody can do is never pinned: its monsters on no map, a fish that is not in `fish.json`. The board opens through an NPC
with `"game": "board"` (the Host), or as the object `Board` in a map (map editor: chest tool, "Wish board").

#### Quests

The steps of a quest in `quests.json` have an `action`: `talk`, `deliver`, `kill`, `mark` and the older ones.

| Field of a `kill` step | Meaning |
|---|---|
| `enemy` | which monster, or several with commas. Left out: any |
| `map`, `count` | only on this map; how many (1) |
| `unhurt` = `true` | a hit on the player starts the count again |
| `seconds` | so much time from the first one on, or it starts again |
| `with` | `dash`, `spin` or `finish` (the third blow in a row) |

A `mark` step has `mark` = `map#word` and is done when that mark is raised (see Marks below): a note was read, a puzzle solved.
The reward can be `rewardCoins`, `rewardItemId` (several with commas) and `rewardSkillPoints`.
**A quest is only offered when all it needs is on a map**: its monsters, its marks, and somebody who drops its materials.
So write the quest first and place the things when you like. Monsters that a quest still needs come back by themselves.

#### Bosses

In `monsters.json`, `withered_tree` and `phantom` read `maxLife`, `attack`, `defense`, `exp`, `lightRadius` and `lightColor`.

**Balance.** A hit of the player is `strength + attackValue` of the sword (a new game has strength 2), times 1 / 1.15 / 1.6 for
the three swings, minus the monster's `defense`. A hit of a monster is `attack * 12 / (12 + armour)`, where armour is the shield's
`defenseValue` plus dexterity - 1; so armour 6 takes a third off and 12 half, but never all. The player starts with 10 life.
Use these as a guide: small monsters live for 2-3 hits, strong ones for 6-8, and 4-6 hits should kill a player with the gear of that stage.
`attack` is the damage in the first phase; the tree gains 1 with every phase.

### `import("ModStorage")` — local-only saves

```lua
local Store = import("ModStorage")
Store.save("progress", { level = 3, unlocked = {"a","b"} })  -- → mods/<id>/data/progress.json
local p = Store.load("progress")                              -- table, or nil if absent
Store.delete("progress")
```

Saved to **your machine only**, under your mod's own `data/` folder. **Never** uploaded to the save
server — it is a separate path with no connection to the cloud save system. This is the *only*
sanctioned way for a mod to persist data; raw file access is blocked.

### `import("Entities")` and friends — full reflection

`import` also gives you a reflective proxy over gameplay classes. On the proxy you can read/write any
permitted public field and call any permitted public method:

```lua
local Entity = import("Entities")     -- entity.Entity
print(Entity.DIR_UP)                  -- read a static field
local e = Entity.new(gp)              -- reflective constructor
e.maxLife = 50                        -- write a public field
e.speed = 3
```

Built-in aliases: `Entities`/`Entity`, `Player`, `Projectile`, `Particle`, `GamePanel`, `Config`,
`Color`, `InteractiveTile`. Any other class can be imported by its full name
(e.g. `import("object.OBJ_Chest")`) as long as it is not sealed.

### Events

| Event | Fired | Args |
|---|---|---|
| `ready` | Once, after the world is set up | `gp` (GamePanel) |
| `update` | Every fixed simulation tick (60/s) during play | `gp` |
| `break` | When a breakable (crate/vase/…) is destroyed | the tile |
| `mapLoad` | When a map finishes loading | *(reserved)* |

A callback that errors is logged and, after repeated failures, disabled — a broken mod can never
crash or stall the game loop.

---

## Security model — what is sealed, and why

Mods get full reflection over gameplay, but the following are **hard-sealed** and cannot be imported,
invoked, or received from any call. Trying returns an error (for `import`) or `nil` (for a sealed
field/return value):

- **Save server & encrypted saves** — `data.CloudSaveService`, `data.SaveLoad`
- **Multiplayer / networking** — `main.MultiplayerClient`, `main.BleMultiplayerSession`,
  `main.MpMapStreamer`, `main.ServerListManager`, `main.FriendsListManager`
- **Authoritative server** — the whole `server.*` package
- **Authentication / license / transport** — the whole `platform.*` package (License, itch auth,
  BLE, NFC), and `main.Main` (which holds the license key)
- **Crypto & dangerous JDK** — `javax.crypto.*`, `java.security.*`, `java.net.*`,
  `java.lang.reflect.*`, plus `Runtime`, `ProcessBuilder`, `System`, `ClassLoader`, raw `java.io.File`
- **Reachability seal** — even on the (allowed) `GamePanel`, the fields `saveLoad`, `mpClient`,
  `serverList`, `friendsListManager`, `bleSession` read as `nil`, so you cannot hop from a permitted
  object into a sealed one.

The seal is enforced at every reflective touch (import, field get/set, method invoke) **and on every
value returned to Lua**, so a permitted call that hands back a sealed object is neutralized to `nil`.

The sandbox also removes the Lua `io`, `os`, `luajava`, `loadfile`/`dofile`/`load` libraries, so there
is no file, process, or Java-interop escape route outside this API.

### Honest limits

This is **soft** isolation, appropriate for a modding API: it reliably keeps well-behaved and casual
mods away from auth/save/server/crypto internals, and guarantees nothing a mod does can flow into the
save-server upload path or the authoritative simulation (**the server never loads mods at all**). It
is *not* a defence against a determined attacker who already controls the machine and JVM — true hard
isolation would require running mods in a separate process, which is a possible future step.

---

## For maintainers: extending the bridge to more subsystems

This first pass wires the loader end-to-end for a representative slice: **mod monsters**
(`MonsterFactory`), the **per-tick update hook** (`GamePanel.update`), the **break hook**
(`Breakable.spawnDestroyBurst`), and **tile dimensions** (`Config` via `ModLoader.preInit`). Every
other content type and hook extends the same three seams:

1. **New declarative content type** (items, NPCs already have registry methods; add a factory hook):
   in the factory's `create(...)` add, before the vanilla lookup:
   ```java
   if (mod.ModContentRegistry.hasItem(id)) return buildItem(gp, mod.ModContentRegistry.item(id));
   ```
   and expose a `Mod.registerX{...}` in `mod.ModApi` (the shared `register(...)` helper already
   flattens a Lua def table into the `Map<String,String>` shape the factories parse JSON into).

2. **New event hook**: pick the exact engine moment, then fire it guarded:
   ```java
   if (!Headless.isEnabled() && mod.ModEventBus.has("myEvent")) {
       mod.ModEventBus.fire("myEvent", mod.LuaConv.toLua(thing));
   }
   ```
   Add the event name as a constant on `mod.ModEventBus`. `LuaConv.toLua` turns any Java object into a
   reflectable proxy (sealed objects become `nil` automatically).

3. **New safe global knob**: add a setter on `mod.ModApi` that validates its input and stores a pending
   value; apply it from `ModLoader` at the right lifecycle point (config-phase knobs, like tile size,
   must be applied in `preInit()` before the world is sized).

**Never** add an alias in `mod.JavaBridge` or a registry hook for a sealed subsystem, and when adding
a new gameplay field that must not be reachable, add it to `SEALED_FIELDS` in `mod.SecurityGate`.
`SecurityGate` is the single source of truth for the seal — all four enforcement points live there.

## Weather

The map property `weather` in Tiled says what falls on a map:

| Value | Meaning |
|---|---|
| `CLEAR` | always dry (also without the property) |
| `SHOWERS` | dry for 4 to 7 minutes, then 1.5 to 2.5 minutes of rain or sometimes a storm |
| `INDOORS` | dry, but you hear those showers dully from outside |
| `RAIN`, `STORM`, `SNOW` | always that |

Drops splash on the ground, and make rings on layers whose name starts with `Water`. The sounds are in `core/assets/res/sound/weather`;
the two rain sounds go round and round, so their end must fit their beginning.

## Sounds of a place

The map property `ambience` in Tiled says what a map sounds like. Several are allowed, with commas between them.

| Value | Always there | Now and then |
|---|---|---|
| `village` | a breeze, crickets at night | birds by day, an owl at night |
| `cave` | a deep hum | drops of water |
| `woods` | cold wind | an owl, cracking branches |
| `lake` | waves | a loon, creaking wood |
| `dungeon` | a rumble | chains, a far thud |

Without the property a map is silent. How often and how loud is listed in `environment/Ambience.java`, the files are in
`core/assets/res/sound/ambience`.

The sound of a step goes by the name of the layer under the feet: `...Dirt...` and `Mud...` are dirt, `Path Grass` and
`Ground_grass` are grass, `Ground_Square` is stone, `Boats...` and `Ground_Fishing` are wood, `Water` is water. What a plain
`Ground`, `Path` or `Floors` layer is made of says the map property `footsteps`: `grass` (also without it), `dirt`, `stone`,
`wood` or `water`.

The lines at the bottom of the loading screen are in `core/assets/res/data/tips.json`.

## A map with rooms, puzzles and a story

The pieces below are objects in Tiled. The Awakening Cave uses some of them; all of them are at work in the bigger version of it,
`docs/maps_old/Awakening_Cave_big.tmx`. To play or open that one, copy it to `core/assets/res/maps`.

### Marks

A mark is a word that the game remembers for good, for example `camp` or `gallery`. One thing raises it, others wait for it.
Marks belong to their map; write `awakening_cave#gallery` to ask about another one. Two more can be asked for:
`fragments:3` (the player has that many memories) and `quest:an_id` (the player has taken that quest).

Marks are raised by:

| Object | Property | When |
|---|---|---|
| `Mark` | `mark` | the player steps into it. With `retry` = true one also begins again here after dying |
| `SpawnZone` | `raises` | all its monsters are dead; the zone is then over for good (give it a `totalLimit`) |
| `ThoughtTrigger` | `mark` | the thought was shown |
| `IT_Lever` | `puzzle`, `order` | all levers with the same `puzzle` were pulled in the right `order` (1, 2, 3...; 0 = any order). The mark is the name of the puzzle |
| `IT_Plate` | `signal`, `heavy` | all plates with the same `signal` are down at once. `heavy` = true needs a big crate or barrel |
| `IT_Statue` | `signal`, `faces`, `goal` | all statues with the same `signal` look where they must (`goal`: up, down, left, right). A hit turns them |
| `IT_FightArea` | `signal` | all monsters that began inside this box are beaten. They do not leave it while the fight goes on |
| `IT_CrackedWall` | `signal` | it was broken |
| `Note` | `signal` (in the editor: Read sends) | it was read |

These wait for a mark in their property `after` (without it they are there from the beginning):

| Object | What happens |
|---|---|
| `SpawnZone` | its monsters come. `ink` = true lets them crawl out of puddles. A zone with `after` = `gallery_wrong` sends one monster for every mistake in the puzzle `gallery` |
| `IT_Gate` | it opens. With `startsOpen` = true it is open at first, and shut only during the fight with that signal |
| `IT_Bridge` | planks come out over its whole box, and one can walk on them |
| `Chest` | it appears. It stays empty for good once it was opened |
| `IT_InkWall` | one tile of living ink in the way; it melts |
| `Lighting` | it begins to shine. With `near` = 5 only while the player is within 5 tiles |
| `ThoughtTrigger` | it can be heard. `voice` = true makes it the voice of somebody else |
| `KeyHint` | it can be seen |

`GreyZone` takes the colour out of a place `until` its mark is raised (not with graphics on Low).

### Puzzles and secrets in the map editor

Ctrl+E opens the editor (with the debug keys on, Ctrl+D). The tool **Secrets** places all of this without Tiled. The "Signal" in the
menu is the mark: give the same number to what sends it and to what waits for it, and a dotted line shows the pair.

- What is solved stays solved. Levers and statues of an unsolved puzzle go back when the player comes to the map again, and broken crates near an unsolved plate are there again.
- `IT_CrackedWall`: breaks from a spin or a dash attack. It looks like the wall tiles beside it, or like a rock with `look` = `rock`. Paint the floor first, then put the wall on it. What blocks the way under it no longer counts when it is broken.
- `IT_PaintingPiece` with `piece` = 1 to 5: five on a map make its painting whole (1 skill point and 100 coins). The journal shows it.
- `Note` with `text` and `look` (`paper`, `sign`, `stone`): a `|` in the text begins a new page.
- Crates cannot be pushed in multiplayer, so do not put a plate in the only way on.

### Teaching a key

A `KeyHint` shows the player's own key for an `action`: `move`, `attack`, `dash`, `charge`, `cut` (attack during a dash), `lever` or `journal`.
It goes away when the player has *done* it, and does not come back. `text` is the word next to the key, `range` from how many tiles it can
be seen (4), `over` = true lets it float above the player. `after` and `until` are marks.

### Smaller things

- A `Breakable` with `needs` = `charge` breaks only under a charged hit.
- `Breakable` kinds: `small_` or `big_` with `crate_dark`, `crate_light`, `barrel_dark`, `barrel_light`, `blue_vase` or `brown_vase`. The player pushes them by walking (not with `needs`, and not in multiplayer). They stand in their old place when the map is entered again.
- The map property `drips` = true lets drops fall on the `WaterZone`s.
- A `MemoryGate` with `requiredFragment` opens with that one memory. Who has been behind it before may always pass.
- An NPC on a map can have `afterQuest` and `untilQuest`: the person is only there after the first quest and until the second is done.
- `solidArea` and `hurtArea` (`x`, `y`, `width`, `height`, for tiles of 64) for monsters and NPCs: where they stand, which nobody can walk into, and where they can be hit. Without `hurtArea` a box around the middle of `solidArea` is used. Press H in the game to see both (pink line and filled).
- `nuggetChance` (0 to 1) for monsters: how often one leaves a gold nugget, worth 100 coins, besides its coins. Bosses always leave one.
- `standsOnProp: true` for an NPC who stands on a table or a carpet: the shadow is drawn on that, not hidden below it.
- A state of an NPC in `npcs.json` can have `requiredFragmentId` (needs that memory) and `once` (a mark; the state is over when it was heard).
- A quest step can have smaller goals in `before`: `"map#mark=Text|fragments:3=Text"`. The first one that is not reached yet is shown.

**Light.** Put a `Lighting` object just below the foot of what glows, not inside it, or the foot throws a hard shadow.

### Pictures you can draw yourself

The game makes these itself, and uses your file as soon as it exists.

- `res/memories/<fragment id>.png`, 96x56: the painting of a memory. Without one, `unfinished.png` is shown.
- `<picture>_pieces.png` next to the picture of a crate, barrel or vase: what it breaks into. Square cells in a row, up to 16x16 each, without a shadow.
- `res/Interactive/gold_nugget.png`: gold on the ground.
- `res/paintings/<map id>.png`, 96x56: the torn painting of a map. Without one, `unknown.png` is shown.
- `res/Interactive/secrets/<look>/`: plates, statues, bridge, rock, cracks and notes, once for each look: `village`, `lake`, `woods` and `cave`. Keep the size of the files. The map decides the look; the property `style` (in the editor: Style) changes it for one thing. What a look does not have is taken from `village`. `piece.png` is the same everywhere.
- `res/materials/<item id>_ground.png`: a small picture of a material lying on the ground. Without one its picture in the bag is shown.

Do not paint a shadow under people, monsters, crates, vases, statues, signs, stones or chests: the game draws it.

### Building the big cave again

`python tools/cave/cave.py install` (needs Python with Pillow) draws `docs/maps_old/Awakening_Cave_big.tmx` again from
`docs/maps_old/Awakening_Cave_rework_source.tmx`. The cave of the game is not touched.

### A new storyline

A person wants something, something is in the way, the player finds a piece of their past, and the person changes in a way one can see.
One quest, one memory and one NPC state with that memory are enough to begin.
