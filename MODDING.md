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

#### Monster pictures

One sheet holds everything a monster does. In `monsters.json` it needs only `"sheet": "/res/monster/Painted_Crab"` (no `.png`).
Look at `res/monster/Painted_Crab.png` as an example. From top to bottom, with four rows each (down, left, right, up):

| Rows | What it does | Frames |
|---|---|---|
| 1-4 | stands | 4 |
| 5-8 | walks | 6 |
| 9-12 | attacks: 1-4 winds up, 5-6 strikes, 7-8 recovers | 8 |
| 13-16 | is hit | 3 |
| 17-20 | dies | 8 |
| 21-24 | waits: now and then, when nobody is near | 8 |
| 25 | colour squares, can be left out | |

Frames are square, and all rows start at the left. The sheet is as wide as 8 frames. A frame of 32 pixels is as wide as a tile; a larger
one gives more room and not larger pixels. Normal monsters have 48, bosses 96 or 128. No sheet may be taller than 4096 pixels.

**Colours:** row 25 starts with a line of 2x2 squares, one for each colour of the drawing. Every line below it is another version of the
monster: the same colours in the same order, but changed. Which version a monster gets depends on where it stands, or see `colours`.

| Field | Meaning |
|---|---|
| `sheet` | the picture |
| `frames` | if you drew more or fewer: `"4,6,8,3,8,8"`, in the order above |
| `colours` | when it takes its next version: `life` (as it loses life: the gold falls off `Gilded_Lie.png`) or `attack` (another one for each blow, like the paint of `Brushstroke.png`). Left out: it keeps the one it has |
| `stride` | how many pixels it walks in one round of its walking frames (40). Its feet slide: make it smaller. They run: larger |
| `hover` | for one that flies: how many art pixels above its shadow |
| `hides` | `true`: it looks like the first waiting frame until somebody is within 3 tiles, then plays the row once and is awake |
| `projectileType` | `arrow`, or the path of a picture with four rows and two frames each, like `/res/projectiles/Paint_Dust` |

`attackStrikeFrame` and `attackRestFrame` (below) also work with a sheet. If the sheet is missing or has the wrong size, the log
says why, and the monster gets a stand-in picture. A sheet that you save while the game runs is shown at once. The older fields
`spriteSheet`, `attackSheet`, `hurtSheet` and `deathSheet` still work.

#### Monster attacks

Without an `attackStyle` a monster hurts whoever touches it. With one it is only dangerous while it strikes,
and it can be dodged. Monsters with `aiBehavior` `melee_chase` or `pack_hunter` use it. Times are in ticks
(60 = 1 second), distances in pixels for 64 px tiles; everything but `attackStyle` has a default.

| Field | Meaning |
|---|---|
| `attackStyle` | `burst` (all around it), `breath` (straight ahead) or `lunge` (a leap) |
| `attackWindup`, `attackActive`, `attackRest`, `attackPause` | how long it winds up, hurts, recovers, and waits before the next one |
| `attackRange`, `attackReach`, `attackSpeed` | how near it starts, how far it hits, how fast it leaps. For a `lunge`, `attackReach` is a long blade: so far ahead of it the leap hits too (0) |
| `attackWidth` | how wide a `breath` hits (48) |
| `attackMarks` | `true`: while it winds up, the ground shows where it will land. Use it for everything that reaches further than its picture |
| `attackSteady` | `true`: only a heavy blow interrupts it |
| `attackStubborn` | `true`: hits do not hold its next attack back, and it can be interrupted only every 6 seconds. For strong ones |
| `patience` | how many blows in a row it takes before it strikes back, and is not stopped by plain blows meanwhile (2; 3 for one with `attackStubborn`) |
| `attackAgain` | how many more strikes follow at once, with only a short warning |
| `attackSlows` | ticks that a hit slows the player down |
| `attackSheet`, `attackFrames`, `attackStrikeFrame`, `attackRestFrame`, `attackScale`, `attackOffsetY` | its pictures, and the frames (from 0) where the strike and the recovery begin |
| `hurtSheet` + `hurtFrames`, `deathSheet` + `deathFrames` | pictures for being hit and dying |
| `poseRows` | order of the rows in those sheets, e.g. `"down,up,left,right"` |

`aggroRange` (tiles) is how far it finds the player: a circle around it, half as far in high grass and a little less behind its back, and never through a wall or up and down a hill. It lets go 3 tiles further away. The hitbox view shows the circle.

How a monster fights, all optional:

| Field | |
|---|---|
| `guards` | `"all"`: between its attacks it stops blows from the front and strikes back at once; a heavy, charged, dash or spin blow breaks the guard, and from the side or behind there is none. `"half"`: stops half of the damage until it strikes |
| `dodges` | 0 to 1, how often it jumps aside from a charged blow |
| `circles` | `true`: goes round the player quickly. In a group the first one keeps the player busy and the others leap at their back |
| `aimsAhead` | `true`: aims where the player is walking to. Already on for those that shoot |
| `callsNearby` | so many tiles around it the others come too when it finds the player or is hit (5; 0 = nobody) |
| `attackCrowded` | it strikes at once if the player stays right beside it for so many ticks |
| `closeStyle` | a second attack for a player who stays right beside it or gets behind it. It has the same keys as the first one with `close` in place of `attack`: `closeWindup`, `closeRange`, `closeReach`, `closeMarks`... |
| `rage` | percent of its life: below that it is quicker for good, and leaps once more |

Those with an `attackStyle` keep their distance between two attacks and share the sides around the player; two at most wind up at once. If they lose the player they go where they last saw them, look around and walk home. Those that shoot change sides after two shots, and shoot at once when they can't get away. Those with `phasingCycleDuration` come back beside or behind the player. `attackStubborn` ones (bosses) do none of this, they only wait a little longer before some attacks.

A plain blow throws a monster out of its attack only once in 3 seconds, a heavy one (third swing, charged, dash) as well.

Any monster can have a `hitSound`, what a blow on it sounds like: `splat`, `metal`, `wood`, `ice` or `ghost`. The sounds
are the files in `res/sound/combat`, replace them with your own `.wav` under the same name.

`drop` is an item id that it leaves behind, with `dropChance` (0 to 1; always if left out). `calls` is a monster that comes to
help once, at half of its life, and `callsCount` how many come (2). `lightRadius` (tiles), `lightColor` and `lightRise` are its light;
`lightRise` lifts it up by so many pixels, for tall ones. A monster with `questOnly` = `true` can stand on a map, but is
only there while a quest wants it dead. In the map editor you always see it, and in a test with *Play from here*.

#### Weapon traits

For items of type `sword`, all optional: `swingSpeed`, `swingReach` and `swingWalk` (walking speed while
swinging) in percent; `piercing` (heavy hits ignore armour), `staggers` (every hit stops an attack),
`burning` (sets monsters on fire) and `shadowStrike` (a shadow repeats the third hit, the dash attack and the spin),
each `true` or left out. The weapon's picture is 32x32 and points to the upper right.
`dashAttack` is what an attack out of a dash does: `cut` (through everybody, the usual one), `stab` (two quick stabs),
`slam` (a jump that hits all around), `fire` (leaves burning ground) or `shadowStep` (appears behind the nearest monster).
`throw` is how it flies when it is thrown: `light` (short), `fast`, `pierce` (ignores armour), `heavy` (slow, shakes the ground,
breaks cracked walls), `fire` (leaves burning ground), `through` (through all monsters), `far` (furthest, stops attacks) or
`oath` (through all monsters, and comes back when called without the skill).

#### People

Optional fields of an NPC: `greetings` (a list of short lines, said when the player walks past), `reactions`, `lightRadius`
in tiles (2 if left out, 0 for no light) and `lightColor` such as `"#FFC878"`. Without a `portrait` the
dialogue shows the NPC's own picture. The marks over their heads follow from the quests.

`reactions` are lines for special moments, for example `"reactions": { "night": ["Good night!"], "hurt": ["You need rest."] }`:
`hurt` (the player has 40% life or less), `withered_tree` and `phantom` (that boss is beaten, said once), `night` and
`rain` (outdoors), and `swing` (the player swings a weapon next to them and there is no monster around).

`chat` is small talk: `"chat": [{"say": ["First box.", "Second box."], "after": "a_quest"}, ...]`. It is said when there is nothing
about a quest to say, first what was not heard yet. Every entry can have conditions: `after`, `during` and `before` (a quest),
`boss` (that one is beaten), `memory` (the player has it), `time` (`night`), `weather` (`rain`)
and `stone` (`there` or `taken`: the sword in the stone; nothing is said while no map has one).

A shop can open later, with `"afterQuest": "a_quest"` inside `shop`. An item in it can have `"needs": "iron_ore:3, ink_heart:2"`:
materials that are paid besides the coins. Such a thing can be made once. A sword or shield is then hammered (see Forging below).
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

`"game": "cups"` is "Find the Coin": a coin under one of three cups, up to four rounds, each faster and for more. One may take the
coins after every round. It ends after five games, or when 100 coins were won. The coin is always where it was seen to go.

**Forging.** A sword or shield from a shop item with `needs` goes on the anvil after it is paid. Three blows into the bright field make
it a *fine* piece: 1 more attack or defense, "Fine" before its name and a star on its picture. Otherwise it is an ordinary one, and can be
hammered again for a quarter of its price. A fine piece has the id of the ordinary one with a `+` behind it: `tempered_sword+`. That
works wherever an item id is asked for (chests, rewards, maps), for every sword and shield in `items.json`. Quests and gates that ask
for the ordinary one accept it too. The pictures of both games are in `res/minigames`.

**Archery** (`"game": "archery"`) is played out in the world, not on a screen of its own: targets come out of the ground around the
player, wherever that NPC stands. It needs some open ground about 4 to 7 tiles away; if there is none, the NPC says so. Three rounds of
six lent arrows: targets that stand, targets on a rail beside a straw man, targets that hide again. Middle 3, ring 2, edge 1, the straw
man costs 2, and from nearer than 3 tiles a hit is worth 1. 20, 30 and 40 points give 15, 25 and 40 coins, once each. After the first
game the player keeps the bow (item `bow`) and 12 arrows; talking to that NPC fills them up again. See `minigame/Range.java`.

**The bow.** `res/weapons/bow.png` is 32x32 and shoots to the upper right; the game turns and bends it by itself.
`res/projectiles/bow arrow.png` is the arrow, of the hero and of skeleton archers, with its tip at the upper right. All arrows that lie about belong to the player and come back when the map is left; only deep
water keeps them. An arrow pulls levers, turns statues, breaks light things, shakes fruit off trees and makes a noise monsters go and
look at. From a hill or a high bridge it flies further and hits harder.

**Music** (`"game": "music"`): the tunes are in `tunes.json`, in the order in which they open; 70% on one opens the next.

| Field of a tune | Meaning |
|---|---|
| `id`, `name` | its name in the save, and on the sheet |
| `beat` | milliseconds of a quarter note |
| `bar` | how many eighths are in a bar (8) |
| `travel` | how long a note is on its way, 60 is a second |
| `coins` | for the first time at 70% |
| `duet` | `true`: open only after the quest `the_forgotten_tune`, and the Musician is on the sheet |
| `melody` | what the player plays, one text for each bar: `"D5:2 E5 F#5 -:4"`. A number behind `:` is the length in eighths, `-` is a rest |
| `lute` | what is played along by itself, written the same way |

The arrows follow the melody by themselves: up, down, and to the side for a leap.

**Prizes.** Four things stand on the shelf in the journal: `star_cup`, `bone_die`, `little_flute`, `golden_arrow` (`res/minigames/<name>.png`,
24x24). The scenes are there too: `tent` and `tavern` are 640x300, drawn with one pixel per art pixel.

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
| `win` + `count` | a game id: `dice` (rounds won), `cups` (coins found), `forge` (fine pieces), `music` (tunes at 70%) or `archery` (games with 20 points) |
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

In `monsters.json`, `withered_tree` and `phantom` read `maxLife`, `attack`, `defense`, `exp`, `lightRadius` and `lightColor`
(for the tree three colours with commas, one for each form). `"isBoss": true` slows the world down for a moment at the last blow.

`gilded_lie`, `green_shade` and `brushstroke` are ordinary monsters with a large sheet, and only there for their quests. Put them on a
map with the map editor.

`gilded_lie` is wanted in the map `golden_glade`. A `BossIntroTrigger` (`bossName` = its `name`) shows any monster with `"isBoss": true`.
`lines` is what a monster says in the fight, at so many percent of its life: `"99=First words.|50=Half is gone.|0=The last ones."`

**Their pictures** are in `res/bosses`. A sheet starts with the 24 rows of every monster. Below them are the moves that only this boss
has: four rows if a move goes to a side, one row if it goes all around.

| Sheet | Frame | Rows from 25 on |
|---|---|---|
| `Withered_Tree_1.png` | 128 | throws leaves (4 rows), stomps (1) |
| `Withered_Tree_2.png` | 128 | the same, then roots (1) |
| `Withered_Tree_3.png` | 128 | the same, then whirl (1, one full turn), thorns (1) |
| `Phantom.png` | 96 | none |
| `Echo.png` | 96 | dash (4 rows, 6 frames), vanish (1, backwards when it comes back) |

Some of the usual rows mean more here. *Dies* is the change into the next form on the first two sheets of the tree and on `Phantom.png`,
and the death on `Withered_Tree_3.png` and `Echo.png`. *Waits* is the sleeping tree that wakes up on `Withered_Tree_1.png`, and the wail
in front of the camera on `Phantom.png`. In every attack the fifth frame is the one that hurts. The shots are
`res/projectiles/Leaf_Blade.png` (four rows) and `Thorn.png` (eight: down, left, right, up, then down left, down right, up left, up right).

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
| `lush` | a quiet hum and a breeze | drops of water, birds far away |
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

## The air of a place

The map property `particles` says what floats in the air, several with commas: `pollen`, `petals`, `spores`, `ash`, `mist`, `dust`,
`embers`, and falling leaves: `leaves` (green), `autumn` (orange) or `blight` (dark red). In the map editor it is *Air*.

`lightBeams` = `sun`, `moon`, `cave` or `lush` lets beams of light fall from above (*Beams*). Those of `lush` end before the dark rock around the cave. For one
hole in the roof, where you want it, place a *Sun spot*, see "Puzzles and secrets".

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
| `IT_Plate` | `signal`, `heavy`, `stays` | all plates with the same `signal` are down at once. `heavy` = true needs a big crate, `monsters` = true lets monsters press it too, but none that fly. `stays` = `pressed`: the signal counts only while they are pressed; a number: so many seconds longer (the editor offers 3, 5 and 10). Then only gates follow it, and nothing is saved |
| `IT_Statue` | `signal`, `faces`, `goal` | all statues with the same `signal` look where they must (`goal`: up, down, left, right). A hit turns them |
| `IT_Target` | `signal`, `look`, `exact` | all targets with the same `signal` were hit by an arrow. `look` = straw is a straw man, `exact` = true needs the red ring or the middle |
| `IT_FightArea` | `signal`, `monster`, `count`, `waves` | all its monsters are beaten: those that stood in the box from the beginning, and `count` (3) of `monster` that crawl out of ink when the player walks in, `waves` (1) times. They do not leave it while the fight goes on |
| `IT_CrackedWall` | `signal`, `sends` | it was broken. With `sends` = `beaten`: the monsters that came out of it are beaten |
| `IT_Crystal` | `signal`, `stays` | a beam of light is on it, on all with the same `signal`. `stays` as for plates |
| `IT_CrackedFloor` | `signal` | it was broken. One with `gives` = `feet` has no signal |
| `Note` | `signal` (in the editor: Read sends) | it was read |

These wait for a mark in their property `after` (without it they are there from the beginning):

| Object | What happens |
|---|---|
| `SpawnZone` | its monsters come. `ink` = true lets them crawl out of puddles. A zone with `after` = `gallery_wrong` sends one monster for every mistake in the puzzle `gallery` |
| `IT_Gate` | it opens. With `startsOpen` = true it is open at first, and shut only during the fight with that signal |
| `IT_Bridge` | planks come out over its whole box, and one can walk on them. From hill to hill it is a high bridge by itself: see below |
| `Chest` | it appears. It stays empty for good once it was opened |
| `IT_InkWall` | one tile of living ink in the way; it melts |
| `Lighting` | it begins to shine. With `near` = 5 only while the player is within 5 tiles |
| `ThoughtTrigger` | it can be heard. `voice` = true makes it the voice of somebody else |
| `KeyHint` | it can be seen |

**High bridges.** A bridge is high if there is a wall below it at both ends (the edges of two hills, up to one tile behind an end) and ground to walk on between them. Nothing has to be set. Who comes over an end is on it; who comes from the ground between is below it, behind the planks, and cannot get up there. The railing holds everybody, but the hero jumps down if they keep walking against one (not on the upper side). Those on it and those below cannot hit, push or talk to each other. All other bridges, for example over water, are flat.

Its shadow lies as many tiles below it as it is high, and whoever stands in it is darker. The legs come by themselves where there is free ground for their feet, and they block nobody. The art of each look is in `res/Interactive/secrets/<look>/`: `bridge`, `bridge_posts`, `bridge_ladder`, `bridge_rope` and `bridge_legs`.

At a higher hill the planks go in below its edge: they end exactly where the picture of the edge begins. For that the edge has to be made of tiles that `cliffs.json` knows; at others there is only the shadow of the hill. From left to right a rope with rungs leads up or down, seen from the side; up and down the screen it is a wooden ladder.

A high bridge keeps one height. `from` = `left`, `right`, `top` or `bottom` is the end that gives it (the map editor writes down where you began to draw); without it, it is the lower hill. If the hill at the other end is higher or lower, `end` says what is there: nothing = a ladder, `rolled` = a ladder that has to be kicked down from the higher side first (this stays in the save), `wall` = nobody gets up there. From a higher hill the hero can always jump down onto the bridge, up to 3 tiles. The height of a hill comes from the Cliffs tool, hills on hills added up; for hills of normal tiles it is the number of rows of rock below the edge, if `cliffs.json` knows those tiles, and otherwise both ends count as equally high. Beside a hill on the left or right, a ladder comes out as many tiles further up the screen as it is high, so there has to be room on the hill.

`GreyZone` takes the colour out of a place `until` its mark is raised (not with graphics on Low).

### The map editor

Ctrl+E opens it (with the debug keys on, Ctrl+D). F1 shows all keys; the mouse on a tool shows its name, its key and what it does.

- **Select** (B): drag a box, then copy (Ctrl+C), cut (Ctrl+X), put down (Ctrl+V, then click), turn left to right (X) or delete (Del). Drag the box to move what is in it. "Layer: No ground" leaves the floor where it is; "All" takes it too. Each of these is one step for Ctrl+Z.
- **Stamps**: "Keep" gives the chosen part a name, for all maps. They are files in `tools/stamps/` (one `.json` and one `.png` each) and are not part of the game. Another map leaves out tiles whose tileset it does not have, and says how many.
- A copied puzzle (with what sends the signal and what waits for it) gets a signal of its own, unless a quest waits for exactly that one. A copied arrival spot gets a new name.
- **Find** (F): a word finds people, monsters, items, props and tilesets. With no word it shows what was used last and the favourites (the star beside a name, or the middle button on a picture; kept in `tools/stamps/favourites.json`).
- **Layers** (Y): eye = hide, lock = nothing changes there, square = only this one. A click on the name works on that layer. **See through** (T) makes roofs and trees near the mouse thin. None of this is saved.
- **Path** (P): *Width* is 1 to 12 tiles as you see it on the map (also with the wheel). What a click would paint shows at the mouse. *Draw* is Free, or Line and Curve: click point after point, Enter or a second click on the last point keeps the path, Backspace or the right button takes the last point back, Esc throws it away. With Shift a line goes only level, upright or diagonal. *Do* paints or erases. The grounds are the colours of the terrain sets in Tiled.
- **Cliffs** (H): hills, rooms and long walls with a height; the editor finds the tile for each place and blocks the edges by itself. See "Cliffs" below.
- **Nature** (R): choose Meadow, Forest, Shore, Cave floor, Lush cave or Flower field and drag a box. You see plants, trees and rocks before anything is changed: R shows another version, the wheel makes it thicker or thinner, Enter or a click keeps it, Esc throws it away. It keeps off roads, water, walls, doors and all you placed, and never closes a way. "Path" adds a small winding path, on maps that have a path ground; "Old" clears the plants that were there. *Lush cave* leaves hardly a tile bare: most grows at walls, water and trees, and vines hang along the walls. For narrow ways draw them with Path first; it keeps off them.
- **Treasure** (C): click an item on the ground to choose it. With *Take* = no it is only decoration: nobody can take it, there is no key shown at it and it does not sparkle (property `pickup` = false).
- **Map** (O): *This map* sets its title, music, sounds, weather, light, air and so on; you see it at once, Ctrl+Z takes it back and Ctrl+S saves it. *Open* goes to another map. *New* makes one: an empty copy of a map with that look, so it has the same tilesets, layers and path grounds. The file is in `res/maps`, named after the map, and never replaces one that is there.
- **Play from here** (F5, or the green arrow): the hero stands at the mouse and the game runs, with map changes that are not saved yet too. F5 again goes back, and everything is as before: health, bag, gold, quests, monsters, what was broken. Nothing is saved meanwhile. Exits work once the map is saved.

### Ways to another map

The hero walks out by themselves and walks in on the other side. This works for every `MapTransition`, `MapGate` and `Door` without any setting. These properties change it:

| Property | What it does |
|---|---|
| `looksLike` | `road` (brush strokes in the colours of the next map), `house` (a doorway and a circle), `cave` (it gets dark) or `stairs`. Without it the game chooses: a house if that map has the weather `INDOORS`, a cave if its sounds are `cave` or `dungeon`, else a road. In the editor: *Looks like* |
| `spawnId` | the name of the arrival spot on the other map. If that map has no such spot, the hero comes in at the exit that leads back |
| `spawnDirection` | doors only: where the hero looks on arrival. Without it, the way they walk |

If the target map does not exist yet, the way stays closed. Near an exit one already sees and hears the `particles` and `ambience` of the next map; the colours of the strokes are those of `landscapes.json`.

**A cave and its land on one map.** An object `LightCurtain` (a rectangle in the layer `Events`) puts a great light into the mouth of a cave: inside one sees only light where the land begins, and outside only light where the cave begins. Its middle is where the light stands; the cave is below it on the map, the land above it. Leave about 4 tiles of straight way on both sides. There can be one on a map. The Harvest Road has it.

### After a crash

What happened is in `crash_log.txt`. If the map had edits that were not saved, they are in the folder `rescue` (not in git), and the editor offers them the next time it opens this map. Taking them back writes them into the map; the old map is then `rescue/<map>_before.tmx`.

### Cliffs

*Draw* says what you make, *Height* (also Shift and the wheel) how many tiles the wall is high, *Width* (the wheel) how wide the brush is. You see it at the mouse before the click.

- **Hill**: paint the top. **Room**: paint the floor, the rock grows around it; *Around* is only the wall, or all rock. **Long wall**: click point after point, Enter keeps it. The right button cuts something off.
- **Stairs**: click on a wall. Steps or vines, 2, 4 or 6 wide. They need a straight edge that is one tile wider on both sides. The lush cave has both, the other caves have no tiles for them.
- A click on a cliff chooses it: the settings and the kind of rock then change this one. Painting from its edge makes it bigger. Esc lets go, and the next one is new. Painting from the middle of a hill puts a new hill on top of it.
- *Edges* makes the line uneven, always in the same way for the same cliff. *Shadow* is the one at the foot; vines throw it too, steps a short one. With *Jump* the hero can jump down in front, to the left and to the right, if the wall is at most 3 high and there is room: walk against the edge for a moment. This only works from the top, not from the ground beside, behind or at the foot of the hill. From a hill on a hill one lands on the lower one; if its edge is right below, past both, if that is at most 3 together. Who stands behind or beside a hill is hidden by its edge, and their shadow falls on the ground; beside a hill also on its edge, behind it the edge hides it; this also works for edges placed by hand, if `cliffs.json` knows the tiles and a wall is there.
- Where there is no tile for a form (a ridge one tile wide), the form gets a little bigger.

The tiles are in two layers of their own, `Cliffs_under` and `Cliffs`; your other walls are never changed, and a tile of a cliff that you change by hand stays as you made it. What the editor knows about the cliffs is in `res/maps/<map>.cliffs`, beside the map: keep the two together. Without that file the cliffs stay on the map as normal tiles, but the tool cannot change them and nobody can jump off them.

Another *Height* leaves the foot of a hill where it is and moves its top, with its stairs and the hills that stand on it. Trees, chests, bridges and tiles placed by hand stay. `shift` in the `.cliffs` file is how many tiles a top has moved since it was drawn, so that uneven edges keep their form; without it, it is 0. The tops of hills are a little lighter the higher they are (not those of hills made of normal tiles).

**Climbing.** The game knows vines and steps by their tiles, those of `stairs` in `cliffs.json`, also where you placed them by hand. A `stairs` with the `name` `Vines` is climbed with both hands: slowly, with the face to the rock, without attack and dash. The shadow stays at the foot and gets smaller the higher one is. All others are steps: only a little slower. A wall of the layer `Collision` over the vines still stops everybody, so leave a gap there.

The kinds of rock are in `res/data/cliffs.json`. A map can use those whose `sheet` is one of its tilesets. All places are `column,row` in the sheet, counted from 0; more than one place = one of them by chance.

| Name | Tile |
|---|---|
| `c` | the ground on top |
| `nw n ne w e sw s se` | the edge of the top; `s` is the one above the wall |
| `iNW iNE iSW iSE` | the top where only this corner is missing |
| `d1 d2` | both corners are missing: NW and SE, or NE and SW |
| `faceL face faceR` | the wall, repeated for the height (`faceL2 face2 faceR2`: every second row; `faceL3 face3 faceR3`: the third, fifth and so on) |
| `footL foot footR` | its lowest row (`baseL base baseR`: the row above, if it is another one) |
| `wf ef swf sef` | `w e sw se` with a wall beside it; with one more `f` at the end: with the foot of a wall beside it |
| `faceW faceE` | the wall where a part that comes forward stands beside it |
| `below` | what grows on the ground in front of the lowest row; one can walk there |

`foot` is how far down the lowest row blocks, in pixels of 32. `max` is the greatest height. `shaded: true` means that the sheet has a shadow of its own. `fill: true` lays the ground `c` on the top as well. `stairs` has a `name` and the pairs of tiles `top`, `mid` (`mid2`), `foot` and `below`, and its own `sheet` if they are in another one.

`across` names the places whose tiles are parts of one picture, side by side. Those are laid in their order and not by chance, so a long wall doesn't look
like one tile again and again. `lush_wall` is a good example.

### Plants

`res/data/plants.json` lists them, the pictures are `res/Interactive/Patches/<id>.png`: the looks side by side in cells of the same size, drawn in blocks of
2x2 pixels like the tilesets, the foot in the middle of the lowest row. A picture without a line in the file is a simple tuft that moves as one leaf.

**Leaves.** To let the leaves move by themselves, make the picture higher: the first row of cells is the whole plant, and below it comes one row for each
leaf, from back to front, each leaf at the same place in its cell as in the whole plant. Then write how many rows there are in `leaves`. Every leaf bends
above the foot, in its own rhythm; the foot itself stands still. Let them overlap by two or three dots, so that no holes open. Of `soft`, `glow` and `bush` plants the first leaf is the one behind
all others: it moves less, and that of a bush not at all. Flowers can have `heads`: the last rows are then the heads, in the order of their stems, and
follow them a moment later. `reeds.png` and `flower_red.png` are good examples.

**Leaf piles and lily pads.** A pile is laid leaf by leaf in its `color`; its picture is only for the menu of the editor. The picture of a lily pad has a column for each
of its `looks` and six rows: one round of rocking on the water. Every tree that has leaves also has some on the ground below it, in its own colour.

The game draws the shadow below the lowest leaves, and a few blades of the lawn (or crumbs of earth) in front of the foot, in the colour of the tile below.
So leave both out of the picture.

People are drawn before or behind a plant by where the lowest dots of its picture are, so leave no loose dots below the foot.

| Field | Meaning |
|---|---|
| `id`, `name` | its picture and what maps call it; the name in the editor |
| `places` | `village`, `woods`, `lake`, `cave`, `lush`: where the editor and the Nature tool offer it |
| `kind` | `soft`, `flower`, `mushroom`, `bush` (nobody walks through, and only a strong blow strips it), `tall` (monsters see you later in it), `glow` (lights up when somebody is near), `seeds` (the wind takes them; the last look is the bare one), `puff` (dust), `leaves` (a pile of leaves on the ground), `lily` (lily pads, only on water) |
| `looks` | how many pictures are side by side; each plant on the map takes one |
| `leaves`, `heads` | rows with single leaves below the whole plant, and how many of them are heads; 0 is usual |
| `solid` | for a bush how wide it blocks the way, for each look, in dots |
| `picked` | `true` if the last look is the one without berries: it stands there after the first blow, until there can be something in it again |
| `sway` | how much it leans in the wind, 1 is usual |
| `stiff` | how quickly it springs back, 1 is light grass; heavy things have less, and without it, it goes by the `kind` |
| `light` | the colour of a `glow` |
| `color` | the colour of `leaves` |
| `big` | `true` for a large pile, and for lily pads that a frog may sit on |
| `sound` | what one hears of somebody who walks into it: `grass`, `bush`, `reeds`, `leaves` or `none`; without it, it goes by the `kind` |
| `fruit` | chance in percent for a fruit |
| `item`, `itemChance` | an item that may be in it |

`coin`, `heart` and `critter` at the top are chances in percent for every plant; the first blow finds what is in it.

**Blows.** Any blow cuts grass, flowers and mushrooms. A bush only shakes and loses leaves; a dash attack, a spin or a thrown weapon strips it to its twigs. Grass is whole again
after about a minute, a bush after about 90 seconds, and it waits while somebody stands there. All are whole when the player comes back to the map. Fire (a weapon with
`"dashAttack": "fire"` or `"throw": "fire"`) burns them to black stubs, and those take three times as long. The map property `plants` changes that for all plants of a map, `whenHit` for a single one:
`grows` (as above, also without it), `protected` (nothing removes it) or `gone` (once cut it stays away, also in the save). In the editor: *Plants* in "This map", and *Blows* of a plant: click it with the Glove (7).

Until then short stubs stay in the ground, in the colours of the leaves (a bush leaves twigs); the game makes them by itself. Where people walk often, plants lie flat:
about three times over the same place is enough, and after a good minute they stand again. Bushes and mushrooms do not. High grass that lies flat hides nobody.
One that was hit stays empty for ten minutes. In multiplayer they drop nothing. A map holds 4000 plants, trees and crates.

### Trees, rocks and other big things

The tool *Sapling* (4) shows them, those of the place first. `res/data/props.json` lists the newer ones, among them all of the lush cave. A picture has some
cells of the same size side by side, one dot of the art is 2x2 pixels: the last cell is what lies on the ground (its shadow, blades of grass), the one before it the trunk,
and all others are parts of the crown, which move in the wind.

| Field | Meaning |
|---|---|
| `id` | its name in the editor and on the map |
| `picture` | the file in `res/Interactive`, without `.png` |
| `places` | `village`, `woods`, `lake`, `cave`, `lush`: where the editor shows it first and the Nature tool takes it |
| `sort` | what it counts as for the Nature tool: `tree`, `mushroom` and `pillar` go by *Trees*, `rock`, `wood` and `ruin` by *Rocks*, and `wall` is hung on walls |
| `often` | how often the Nature tool takes it; without it never |
| `tiles` | how many tiles wide a cell is |
| `high` | how many tiles of the picture are above the lower edge of the tile it stands on |
| `cells` | how many cells the picture has |
| `foot` | what nobody walks through: wide, high, moved to the right, moved down, in tiles |
| `foot2` | the other foot of an arch; one can walk between the two |
| `sway` | how much the crown moves |
| `leaf` | the colour of the leaves that fall from it |
| `glow`, `glowSize`, `glowUp` | the colour of its light, how many tiles it reaches, how many tiles above the ground it is |
| `clear` | `true`: one sees the hero through it |
| `roof` | `true`: it reaches the roof of the cave, so its upper end leans outwards from the middle of the screen |
| `frames` | how many cells are pictures of the same thing one after the other, for water that runs |

`tiles/LUSH CAVE/Objects.png` has the same things as normal tiles, for maps made in Tiled. Those only stand there: they don't move and give no light, and the way is
blocked only by a wall that you draw.

### Puzzles and secrets in the map editor

The tool **Secrets** (Q) places all of this without Tiled. The "Signal" in the
menu is the mark: give the same number to what sends it and to what waits for it, and a dotted line shows the pair.

- A new piece gets a signal that nothing on the map uses yet, and the next ones near it get the same. *Solved: yes* in the menu means that your running game remembers this signal; click it to forget it. In a test with *Play from here* everything is unsolved at first.
- Nobody can hit, use or take something that is up on a hill while they stand below, or the other way round. Stairs, ladders and vines belong to both; arrows still fly down.
- What is solved stays solved. Levers and statues of an unsolved puzzle go back when the player comes to the map again, and broken crates near an unsolved plate are there again.
- *Crates and hills*: hold a crate, barrel or vase against the edge of a hill of the Cliffs tool and it falls down in front, to the left or to the right, under the same rules as the hero's jump (*Jump* on, at most 3 high). A vase breaks, a barrel rolls on, a big crate crushes small monsters and hurts strong ones. It stays up if there is no room below.
- *Crates and water*: hold it against the shore. A big crate sinks and is a step, one tile big, for everybody and for the next crate. Small crates and barrels float, vases are gone. Where the water is only drawn, without a WaterZone, this works too.
- `IT_Current`: a box over water; what floats in it drifts the way `flows` says (`down`, `left`, `right`, `up`) and comes ashore where there is room.
- *Light*: `IT_Lamp` sends a beam the way it `faces` (right), always or, with `after`, once that signal has come. An `IT_Statue` with `mirror` = true sends a beam on the way it looks and is no part of a statue puzzle; each blow turns it a quarter. While it turns its beam is gone, and then the light runs on from statue to statue, about two tiles a tick. So a crystal with `stays` = `pressed` goes out for a moment and its gate can shut. A beam keeps the height of its lamp or mirror: from a hill it goes over the lower ground and everything on it to a hill of the same height, and never down to a mirror or crystal below. Walls, higher hills, and shut gates, crates and other solid things on its own height stop it; people, monsters and water don't. It ends after 40 tiles. Lamps, statues and crystals must stand in one row or column. The editor shows the beams as if all lamps were burning.
- `IT_ResetStone`: used with the action key, it puts all crates that started within 12 tiles back, also broken and sunken ones. What was solved stays solved. Put one near every puzzle that can go wrong.
- Sunken crates and broken floors are remembered in the save.
- `IT_CrackedWall`: each hit lets the crack grow, the fourth breaks it; a spin, a dash attack, a `heavy` thrown sword or a big crate that falls on it breaks it at once. A big crate pushed against it counts as a hit. With `breaksFrom` = `strong` normal hits do nothing. It looks like the wall tiles beside it, or like a rock with `look` = `rock`. The game paints the crack and the hole itself, in the colours of the wall and never over the grass, so they need no pictures.
  - `behind` says what is there when it is broken. Without it: the floor. Paint that first, then put the wall on it; what blocks the way under it no longer counts. `hole`: a dark hole stays, nobody can walk in. `away`: the hero walks in and comes out on the map `targetMap`, at the spot `spawnId` or at `targetCol`, `targetRow`, as with an exit. It may be the same map. Put an exit or a second cracked wall there for the way back. Such a wall glows a little in the dark. This does not work in multiplayer.
  - `monster` and `count` (2, at most 5): they crawl out of ink at its foot when it breaks, once.
- `IT_FightArea`: `count` = how many of `monster` come in each of the `waves`. Without a `monster` it counts only those you put there; if there are none, nothing happens. When the player leaves for a moment or dies, it begins anew.
- `IT_CrackedFloor`: a box of 1x1 to 4x4 tiles. Four hits break it; a spin, a dash attack, a `heavy` thrown sword, the hero who jumps down on it from a hill or a big crate that falls on it breaks it at once. It stays broken. With `breaksFrom` = `strong` normal hits do nothing. `look`: `slabs` or `ground` (the cracks go over the tiles that are there); without it slabs, and in caves the ground.
  - `gives` = `feet`: every tile falls about 0.7 seconds after somebody stepped on it and is back after 5 seconds. Who keeps walking gets across. Nothing of it is saved.
  - `below` = `away`: one falls through it to the map `targetMap`, at the spot `spawnId` or at `targetCol`, `targetRow`; it may be the same map. Without it there is only a pit: the rim of a broken one stops the hero, and who falls into a crumbling one loses one life, never the last, and stands on firm ground again.
  - Monsters fall in and count as beaten, but no bosses and none that fly. They walk around an open pit; when they chase the hero they step on a crumbling floor. A big crate or barrel fills the pit of a broken one, and one can walk over it; everything else that is pushed in is gone until somebody uses the reset stone.
  - Not in multiplayer: there it is only a floor.
- `IT_Waterfall`: a box on a rock wall; the water comes down at its lower edge. With `after` that signal stops it, and with `first` = `dry` the signal lets it run. A held signal works too. With `behind` = `away` there is a way behind it, to `targetMap` and `spawnId` or `targetCol`, `targetRow`, as with a cracked wall: without a signal one walks right through the water, with one it has to be stopped first. No name is shown over it while it runs. It is heard from nine tiles away.
- `IT_BigLeaf`: a leaf of 2x2 tiles on water. It carries the hero for 1.5 seconds, goes under and is back after 3. In a light beam it stays up. A crate that is pushed on it sinks it at once, and then floats or, a big one, is a step.
- `IT_Bouncer`: throws whoever steps on it the way `throws` says (`right`), `far` = 2 to 4 tiles, over walls and water and up onto a hill. Monsters (no bosses, none that fly) and small crates fly too. If nobody could stand there it does nothing; the editor shows the place, red if there is no room. One mushroom can throw onto the next.
- `IT_Vine`: hangs down `length` tiles (2, 1 to 5). With `berries` = true it gives light; who picks them gets a life back and shines for a minute. They are ripe again after three minutes, also if one leaves the map. `look` says what hangs there: `vine` (also without it), `roots`, `moss`, `spike` (stone) or `blossom`, which drops glowing pollen; the last two have no berries. All of them hang from the roof: the upper end is closer to the eye and moves a little more than the ground when one walks by.
- `IT_SunSpot`: a hole in the roof. The sun falls on a patch of ground, `wide` = 1 to 9 tiles (4), with pollen and the moving shadows of leaves (`leaves` = false: without them). Where there is night it is the moon.
- `IT_Animal` with `kind`: `salamander` (comes to who stands still, flees from blows), `golden` (feed it while you shine from a glow berry; then it follows on this map and stops at cracked walls and floors, hidden chests, painting pieces and waterfalls with a way behind them), `frog`, `moths` (they glow), `fish` (only in water).
- Not in multiplayer: vines and waterfalls are only for the eye there, leaves carry nobody and mushrooms do nothing.
- `IT_PaintingPiece` with `piece` = 1 to 5: five on a map make its painting whole (1 skill point and 100 coins). The journal shows it.
- `Note` with `text` and `look` (`paper`, `sign`, `stone`): a `|` in the text begins a new page.
- `SwordStone`: a sword in an old stone. `needs` is the level that pulls it out (12), `sword` any item of type `sword` (`heirs_oath`), `style` the look. It says how close the player is, looks looser with every third level, and stays empty for good.
- A thrown sword pulls levers, turns statues, breaks pots and crates and cuts grass, so a lever behind water can be a puzzle. It bounces off walls and what blocks the way, and comes down in the ground about a tile away; never in water or in a wall. For a cracked wall it is one hit, a `heavy` one breaks it; crates with `needs` do not mind it at all.
- Crates, statues, chests, trees, plates and plants go by the feet of the hero; walls, hills, water and gates by the waist. Crates press plants down as well.
- Crates cannot be pushed in multiplayer, so do not put a plate in the only way on.

### Teaching a key

A `KeyHint` shows the player's own key for an `action`: `move`, `attack`, `dash`, `charge`, `cut` (attack during a dash), `lever`, `shoot` (once they have the bow) or `journal`.
It goes away when the player has *done* it, and does not come back. `text` is the word next to the key, `range` from how many tiles it can
be seen (4), `over` = true lets it float above the player. `after` and `until` are marks.

### Smaller things

- A `Breakable` with `needs` = `charge` breaks only under a charged hit.
- `Breakable` kinds: `small_` or `big_` with `crate_dark`, `crate_light`, `barrel_dark`, `barrel_light`, `blue_vase` or `brown_vase`. The player pushes them by walking (not with `needs`, and not in multiplayer). They stand in their old place when the map is entered again.
- The map property `drips` = true lets drops fall on the `WaterZone`s.
- A `MemoryGate` with `requiredFragment` opens with that one memory. Who has been behind it before may always pass.
- An NPC on a map can have `afterQuest` and `untilQuest`: the person is only there after the first quest and until the second is done. `after` and `until` do the same with marks (`until` can name several with `|`, any of them ends it). Nobody comes or goes while the player can see the spot. The same person can stand on a map several times, each time with other marks: so somebody walks ahead.
- `solidArea` and `hurtArea` (`x`, `y`, `width`, `height`, for tiles of 64) for monsters and NPCs: where they stand, which nobody can walk into, and where they can be hit. Without `hurtArea` a box around the middle of `solidArea` is used. Press H in the game to see both (pink line and filled).
- `nuggetChance` (0 to 1) for monsters: how often one leaves a gold nugget, worth 100 coins, besides its coins. Bosses always leave one.
- `standsOnProp: true` for an NPC who stands on a table or a carpet: the shadow is drawn on that, not hidden below it.
- A state of an NPC in `npcs.json` can have `requiredFragmentId` (needs that memory) and `once` (a mark; the state is over when it was heard).
- A quest step can have smaller goals in `before`: `"map#mark=Text|fragments:3=Text"`. The first one that is not reached yet is shown.

**Light.** Put a `Lighting` object just below the foot of what glows, not inside it, or the foot throws a hard shadow.

### Pictures you can draw yourself

The game makes these itself, and uses your file as soon as it exists.

- `res/memories/<fragment id>.png`, 96x56: the painting of a memory. Without one, `unfinished.png` is shown.
- `<picture>_pieces.png` next to the picture of a crate, barrel or vase: what it breaks into. Square cells in a row, up to 16x16 each, without a shadow. Without one it breaks into parts cut from its own picture.
- `res/Interactive/gold_nugget.png`: gold on the ground.
- `res/paintings/<map id>.png`, 96x56: the torn painting of a map. Without one, `unknown.png` is shown.
- `res/Interactive/secrets/<look>/`: plates (`plate.png`, eight frames of 16x16: up, half, down and only the glowing sign, then the same for the heavy one), statues, bridge, rock, cracks, notes and `sword_stone.png` (four frames of 48x48: whole, broken, the crack in white, with a sword for the editor) `bridge_posts.png` (24x16: a post, 8x3 of rope and 8x5 of the front of a plank) and `statue_light.png` (96x180: what glows on `statue.png` when a beam hits a `mirror`; four looks across, and below each other the face with the cracks, then the lit side for light from the left, the right, above and the front. Without this file a look does not glow), `gravestone.png` (20x20, drawn as big as the rocks: a `Note` with the look `stone`), once for each look: `village`, `lake`, `woods`, `cave` and `lush`. One pixel of these is 4 on the screen, like in the tiles. Sizes of one frame: `statue` 24x36 (looking down, left, right, up), `lamp` 20x32 (the same four, dark and then lit), `crystal` 20x32 and `reset_stone` 20x24 (dark, lit), `plate`, `floor`, `rock` and `cracks` 16x16. The beam runs 25 pixels above the lower edge of a statue, lamp or crystal, so put its face or glass there. A picture 48 or more high is taken for the older kind and drawn half as big. Keep the size of the files. The map decides the look; the property `style` (in the editor: Style) changes it for one thing. What a look does not have is taken from `village`. `piece.png` is the same everywhere.
- `res/Interactive/secrets/`: `vine.png` and `vine_<look>.png`, `bouncer.png`, `big_leaf.png`, `waterfall.png`, `waterfall_hole.png`, `salamander.png` and `sun_spot.png`, the same for all places. One pixel is 4 on the screen here too. Keep the size of the files.
- `res/materials/<item id>_ground.png`: a small picture of an item lying on the ground. Without one its picture in the bag is shown. Fish flap a little when they land.
- `res/materials/<item id>_stuck.png`, 13 wide: a sword that stands in a `SwordStone`, hilt up. Its lowest 3 rows are only seen when it is pulled. Without one its picture in the bag is turned.
- A weapon or shield needs nothing extra: its picture from the bag is turned, and it sticks in the ground or leans on something. With `"glow": "#8cdcff"` in `items.json` it gives light and sparks of that colour while it lies there (any item can have it). A weapon with a heavy head (much more to see in the upper right than in the lower left) stands on its handle.

Do not paint a shadow under people, monsters, crates, vases, statues, signs, stones or chests: the game draws it.

### Building the big cave again

`python tools/cave/cave.py install` (needs Python with Pillow) draws `docs/maps_old/Awakening_Cave_big.tmx` again from
`docs/maps_old/Awakening_Cave_rework_source.tmx`. The cave of the game is not touched.

### A new storyline

A person wants something, something is in the way, the player finds a piece of their past, and the person changes in a way one can see.
One quest, one memory and one NPC state with that memory are enough to begin.
