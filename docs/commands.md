# Commands

Type slash commands in the game chat box. `<value>` is required; `[value]` is optional. Names and aliases follow the English stock client (`/help` shows localized client help).

## Player commands

### Chat and availability

Type a message without a slash to speak in the current scene.

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/help` | `/help` | Show command help. |
| `/shout message (/yell, /y)` | `/shout Over here!` | Shout in the current scene. |
| `/think message` | `/think Which way?` | Show a thought bubble. |
| `/emote message (/me, /em, /e)` | `/me checks the map` | Send a written emote in the current scene. |
| `/zone message (/z, /zonechat, /1)` | `/zone Anyone going to the Bazaar?` | Chat across scenes in your current zone. |
| `/trade message (/tradechat, /2)` | `/trade Selling a Calibur` | Trade channel for your current zone. |
| `/join (zone trade)` | `/join trade` | Enable a zone or trade channel. |
| `/leave (zone trade)` | `/leave trade` | Disable a zone or trade channel. |
| `/party message (/p, /partychat)` | `/party Ready when you are` | Chat with your party. |
| `/tell player name message (/msg, /t, /whisper, /w)` | `/tell Jane Hello` | Whisper an online knight. |
| `/respond message (/reply, /r)` | `/reply On my way` | Reply to the last whisper. |
| `/away message (/afk)` | `/away Back in ten minutes` | Set an auto-reply away message. |
| `/back` | `/back` | Clear your away message. |
| `/ignore player name (/mute)` | `/mute Jane` | Mute a knight in the client mute list. |
| `/unignore player name (/unmute)` | `/unmute Jane` | Remove a knight from the client mute list. |
| `/clear` | `/clear` | Clear local chat display and history. |

### Friends

Use **Social → Add Friend** or **Befriend** on a knight's menu to send a friend request (accepted in mail, declined by deletion, expires after 30 days). Accepted friends persist across restarts with online status and scene (limit: 250 friends per knight). Use **Unfriend** to remove both sides.

Use **Join** or `/joinknight <knight>` to follow a friend into towns or open/friends-only Training groups (private or full groups return the stock refusal).

### Party, inspection, and equipment

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/invite [player name]` | `/invite Jane` | Invite an online knight to your party (any member in an open party, only the leader when it is locked). |
| `/inspect [player name]` | `/inspect Jane` | Inspect a knight in the current scene (privacy rules apply). |
| `/saveloadout <name>` | `/saveloadout Battle` | Save current equipment, battle sprite, harness, and perk (up to 10 case-insensitive names). |
| `/loadout [loadout]` | `/loadout Battle` | List loadouts or equip a saved one (requires equipment access and no active trade; atomic). |

### Travel

Visits deployed destinations (interiors may require mission or party prerequisites):

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/haven (/hh)` | `/haven` | Return to the starting Haven scene. |
| `/townsquare (/ts)` | `/townsquare` | Visit Haven Town Square. |
| `/bazaar` | `/bazaar` | Visit the Bazaar. |
| `/arcade` | `/arcade` | Visit the Arcade. |
| `/garrison` | `/garrison` | Visit the Garrison. |
| `/training` | `/training` | Enter Advanced Training. |
| `/lab (/laboratory)` | `/lab` | Enter the Laboratory. |
| `/hoh (/heroes)` | `/hoh` | Enter the Hall of Heroes. |
| `/auction (/ah)` | `/auction` | Visit the Auction House. |
| `/alchemy (/craft)` | `/alchemy` | Visit the alchemy machine. |
| `/bechamel (/accessory)` | `/bechamel` | Visit Bechamel's accessory station. |
| `/punch (/uv)` | `/punch` | Visit Punch's station. |
| `/vise (/unbind)` | `/vise` | Visit Vise's station. |
| `/sybil` | `/sybil` | Visit Sybil. |

`/training` can show the stock abandon-party confirmation. That prompt is client-side and follows the saved **Abandon Party** preference, so saving it off teleports directly. The server receives only the destination token.

### Emotes and signals

A knight name is optional for targetable emotes and must be in your scene. Signals affect only your own knight.

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/amaze [player name] (/amazed)` | `/amaze Jane` | Targetable emote. |
| `/attack` | `/attack` | Emote or party signal. |
| `/beg [player name]` | `/beg Jane` | Targetable emote. |
| `/belch` | `/belch` | Emote or party signal. |
| `/bored [player name] (/boring)` | `/bored Jane` | Targetable emote. |
| `/bow [player name]` | `/bow Jane` | Targetable emote. |
| `/burp` | `/burp` | Emote or party signal. |
| `/cheer [player name] (/hooray)` | `/cheer Jane` | Targetable emote. |
| `/clap [player name] (/applaud)` | `/clap Jane` | Targetable emote. |
| `/come (/here, /comehere, /interest, /beckon)` | `/come` | Emote or party signal. |
| `/congratulate [player name] (/grats)` | `/congratulate Jane` | Targetable emote. |
| `/crazy [player name]` | `/crazy Jane` | Targetable emote. |
| `/cry [player name] (/weep)` | `/cry Jane` | Targetable emote. |
| `/dance [player name]` | `/dance Jane` | Targetable emote. |
| `/derp (/herp)` | `/derp` | Emote or party signal. |
| `/epicfail [player name]` | `/epicfail Jane` | Targetable emote. |
| `/fail [player name]` | `/fail Jane` | Targetable emote. |
| `/fallback (/retreat)` | `/fallback` | Emote or party signal. |
| `/flex` | `/flex` | Emote or party signal. |
| `/flirt [player name]` | `/flirt Jane` | Targetable emote. |
| `/follow (/followme)` | `/follow` | Emote or party signal. |
| `/frown [player name]` | `/frown Jane` | Targetable emote. |
| `/gaze` | `/gaze` | Emote or party signal. |
| `/giggle [player name]` | `/giggle Jane` | Targetable emote. |
| `/goodbye [player name] (/bye, /farewell)` | `/goodbye Jane` | Targetable emote. |
| `/grin [player name]` | `/grin Jane` | Targetable emote. |
| `/happy [player name]` | `/happy Jane` | Targetable emote. |
| `/helpme (/assistance, /aid)` | `/helpme` | Emote or party signal. |
| `/hi [player name] (/hello, /greet)` | `/hi Jane` | Targetable emote. |
| `/hug [player name]` | `/hug Jane` | Targetable emote. |
| `/hungry` | `/hungry` | Emote or party signal. |
| `/impatient [player name]` | `/impatient Jane` | Targetable emote. |
| `/joy [player name] (/overjoyed, /yay)` | `/joy Jane` | Targetable emote. |
| `/kidding [player name] (/jk)` | `/kidding Jane` | Targetable emote. |
| `/kiss [player name] (/blowkiss)` | `/kiss Jane` | Targetable emote. |
| `/laugh [player name] (/haha, /lol)` | `/laugh Jane` | Targetable emote. |
| `/lonely` | `/lonely` | Emote or party signal. |
| `/look [player name]` | `/look Jane` | Targetable emote. |
| `/love [player name]` | `/love Jane` | Targetable emote. |
| `/no [player name] (/disagree)` | `/no Jane` | Targetable emote. |
| `/point [player name] (/direct)` | `/point Jane` | Targetable emote. |
| `/poke [player name]` | `/poke Jane` | Targetable emote. |
| `/ready (/rdy)` | `/ready` | Emote or party signal. |
| `/rude [player name]` | `/rude Jane` | Targetable emote. |
| `/sad [player name] (/depressed)` | `/sad Jane` | Targetable emote. |
| `/salute [player name]` | `/salute Jane` | Targetable emote. |
| `/shrug [player name]` | `/shrug Jane` | Targetable emote. |
| `/sigh [player name]` | `/sigh Jane` | Targetable emote. |
| `/sit (/sitdown)` | `/sit` | Emote or party signal. |
| `/sleep (/doze)` | `/sleep` | Emote or party signal. |
| `/sleepy [player name] (/drowsy)` | `/sleepy Jane` | Targetable emote. |
| `/smell [player name] (/stink)` | `/smell Jane` | Targetable emote. |
| `/smile [player name] (/beam)` | `/smile Jane` | Targetable emote. |
| `/sniff [player name]` | `/sniff Jane` | Targetable emote. |
| `/sorry [player name] (/apologize)` | `/sorry Jane` | Targetable emote. |
| `/stare [player name]` | `/stare Jane` | Targetable emote. |
| `/thank [player name] (/thanks, /ty, /thx)` | `/thank Jane` | Targetable emote. |
| `/thirsty` | `/thirsty` | Emote or party signal. |
| `/tickle [player name]` | `/tickle Jane` | Targetable emote. |
| `/tired [player name]` | `/tired Jane` | Targetable emote. |
| `/wait` | `/wait` | Emote or party signal. |
| `/wave [player name]` | `/wave Jane` | Targetable emote. |
| `/whine [player name]` | `/whine Jane` | Targetable emote. |
| `/wince [player name]` | `/wince Jane` | Targetable emote. |
| `/wink [player name]` | `/wink Jane` | Targetable emote. |
| `/yawn` | `/yawn` | Emote or party signal. |
| `/yes [player name] (/agree, /nod)` | `/yes Jane` | Targetable emote. |

### Guild chat

Guild chat is rate-limited and reaches every online guild member. Guild management (form, invite, ranks, record, well) uses the native client windows.

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/guild message (/g, /guildchat)` | `/guild Hello everyone` | Guild chat (requires guild membership). |

### Player features not available yet

These return an unavailable response instead of performing the action:

| Command (aliases) | Example | Missing system |
| --- | --- | --- |
| `/bug description` | `/bug Stuck after entering a scene` | Bug-report delivery service. |
| `/complain player name (/report)` | `/complain Jane` | Player-report submission service. |
| `/game message` | `/game Ready to start` | PvP game chat. |
| `/guildhall (/gh)` | `/guildhall` | Guild-owned halls. |
| `/officer message (/o)` | `/officer Meeting in Haven` | Officer chat channel (ranks/permissions themselves work in guild menus). |
| `/readyroom (/rr)` | `/readyroom` | Ready-room and dungeon matchmaking. |
| `/recharge [player name]` | `/recharge Jane` | Legacy client command without a server handler. |
| `/set-ident` | `/set-ident` | Forum identity linking. |
| `/team message` | `/team Defend this side` | PvP team membership and chat. |

## GM-only commands

Require a GM account (rechecked server-side on every call). Some developer tools also depend on native client permission tiers.

### Player lookup and moderation

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/who player name` | `/who Jane` | Show an online knight's world ID, scene, and instance. |
| `/kick player name` | `/kick Jane` | Disconnect that knight's active session (does not ban or delete). |
| `/broadcast message` | `/broadcast Server restart in five minutes` | Broadcast to ready online knights. |

### GM travel

Follows normal transition and ownership checks; `/pgo` and `/summon` cannot cross another knight's private instance or an active trade. `/sgo` and `/zgo` can start directly from the native Ready Room (a second travel request is refused while one is pending); `/move` and player-relative commands require an entered scene.

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/pgo player name` | `/pgo Jane` | Go to an online knight's server-observed location. |
| `/summon player name` | `/summon Jane` | Bring an online knight to your location. |
| `/sgo scene name` | `/sgo 30893` | Go to a deployed scene by native name or numeric ID. |
| `/zgo zone name` | `/zgo haven` | Go to a deployed zone by name or numeric ID. |
| `/move x y` | `/move 10 5` | Move within the current scene (blocked coordinates are refused). |

### Items, equipment, and progression

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/item name attr value attr value...` | `/item Weapon/Sword/Proto Sword` | Create one catalogue item for yourself (use F3 Item Creator for extra options). |
| `/grant number` | `/grant 1000` | Add a nonnegative crown amount to your knight. |
| `/set_rank rank subrank` | `/set_rank 4 2` | Set saved rank/subrank without awarding mission rewards. |
| `/level (weapon armor helmet shield) [level]` | `/level weapon 5` | Set equipped gear level within its progression table. |
| `/heat (weapon armor helmet shield sprite) [heat]` | `/heat weapon 50` | Set equipped gear heat percentage (`0–100`; `weapon` applies to all equipped weapon slots). |
| `/level_up (weapon armor helmet shield) [crystals]` | `/level_up weapon 4` | Attempt the native forge upgrade using the configured crystal-tier chance. |
| `/accessorize (armor helmet) [clear \| accessory name]` | `/accessorize armor clear` | Clear or attach a verified accessory to equipped armor/helm (conflicts refused). |

Note: the unmodified client echoes `/heat` confirmations verbatim (e.g. `Set weapon heat to 22.0.`).

### Battle sprites

IDs come from `/sprite_list`; invalid or locked indices are refused.

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/sprite_list` | `/sprite_list` | List owned battle sprites and IDs. |
| `/sprite_equip [id]` | `/sprite_equip 1` | Equip an owned sprite (omit ID for client default). |
| `/sprite_level [level]` | `/sprite_level 10` | Set displayed level on the equipped sprite. |
| `/sprite_power skill power value` | `/sprite_power 0 0 3` | Set a skill power value on the equipped sprite. |
| `/sprite_ultimate skill ultimate` | `/sprite_ultimate 0 1` | Set a skill ultimate on the equipped sprite. |

### Local client debugging

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/sound` | `/sound` | Toggle client sound volume. |
| `/dump (actors sprites influences)` | `/dump actors` | Dump client scene diagnostics to the client log (developer permissions apply). |

### GM effects, flags, and achievements

| Command (aliases) | Example | What it does |
| --- | --- | --- |
| `/fire name attr value attr value...` | `/fire Player/Max Health` | Play one deployed effect at your knight; the F3 Effect Firer uses the same call. |
| `/toggle flag` | `/toggle game_master` | Toggle one native player flag for your knight (`invincible`, `invisible`, `stealth`, `uncollidable`, `fast`, `unlimited`, `debug`, `game_master`, `monster_number`, `mission_test`, `bypass_restrictions`). Stored per knight; unknown or computed bits are refused. `invincible`, `invisible`, `uncollidable` and `fast` are enforced in the scene (damage refused, excluded from targeting, geometry ignored, ×3 speed); `unlimited` is publish-only; `game_master` drives the visible occupant badge (GM icon, else OOO/normal per token and stealth) without changing the account role. |
| `/unlock_achievement knight-name achievement` | `/unlock_achievement Jane REACHED_HAVEN` | Unlock a native achievement for the selected knight only; select another knight first. |

### GM monster spawning

`/spawn` and the F3 **Actor Spawner** invoke the same admin method, resolving a native actor config name or catalogue type ID through `content/monsters/catalog.json` (arbitrary config fields are never accepted). Spawns are all-or-nothing, recheck GM permission from storage, and refuse towns, unknown/unsupported types, invalid positions/counts/radii, or scenes at the 64-monster cap. The local console `monsters [filter]` lists the exact type IDs and why a catalogue entry is refused.

### GM tools not available yet

Explicit placeholders that refuse rather than reporting fake success (`<...>` marks unimplemented definitions):

| Command (aliases) | Example | Missing system |
| --- | --- | --- |
| `/action command argument` | `/action <controller-action> <argument>` | Arbitrary scene-controller actions (only implemented NPC actions dispatch). |
| `/admin message` | `/admin Checking the Bazaar` | Native administrator-object chat. |
| `/advance [number of floors]` | `/advance 1` | Dungeon floor progression. |
| `/debug (command line)` | `/debug <debug-command>` | Native server debug dispatcher. |
| `/depth [depth]` | `/depth 3` | Dungeon depth state. |
| `/drain [player name]` | `/drain Jane` | Legacy mist-energy administration. |
| `/force_bug_report <knight name> [description]` | `/force_bug_report Jane Stuck` | Remote report collection. |
| `/get_values` | `/get_values` | Native runtime-value inspection. |
| `/grant_gift <account name> name attr value...` | `/grant_gift Alice <gift-config>` | Administrative gift delivery. |
| `/grant_reward <account name> <reward id> [param]` | `/grant_reward Alice <reward-id>` | Mission/reward delivery. |
| `/guildinfo guild name` | `/guildinfo <guild-name>` | Guild GM command handler. |
| `/item_pack pack [player name]` | `/item_pack <pack-config> Jane` | Administrative item packs. |
| `/lbroadcast (en fr it de es) message` | `/lbroadcast en Welcome to Haven` | Localized broadcast selection. |
| `/mission missionId` | `/mission <mission-id>` | Mission administration. |
| `/missions` | `/missions` | Mission administration. |
| `/pbroadcast message` | `/pbroadcast Welcome to Haven` | Popup announcement delivery. |
| `/reboot minutes message` | `/reboot 5 Scheduled maintenance` | Cluster/node lifecycle (use local console `shutdown`). |
| `/rename_guild <old name> : <new name>` | `/rename_guild <old> : <new>` | Guild rename command. |
| `/revoke_gift <account name> name attr value...` | `/revoke_gift Alice <gift-config>` | Gift revocation. |
| `/toggle_progress <flag>` | `/toggle_progress tier_2_access` | Native progression flags. |

### GM administration

Tortodrone adds no custom GM chat commands (`!` remains normal chat). Use the local console or WebUI for item grants and account/economy administration.

## Local server console

Entered in the running server terminal with an optional leading `/` (`ac` aliases `account`). Passwords use hidden prompts; destructive deletions require confirmation.

| Syntax | Use | Example |
| --- | --- | --- |
| `help [command] [action]` | Show all commands or help for one command. | `help account create` |
| `status` | Show version, uptime, sessions, resources, memory, outbound counters, and scene cadence. | `status` |
| `backup [directory \| file.dump]` | Write a consistent `pg_dump` snapshot of the deployment schema while running. | `backup` |
| `players` | List active TCP sessions, verified identities, and locations. | `players` |
| `session <session-id>` | Inspect an active connection. | `session 1` |
| `inspect <knight-name>` | Inspect persistent identity, balances, and inventory count. | `inspect Jane` |
| `guild list` | List every formed guild with member count and well balance. | `guild list` |
| `guild info <guild-name>` | Show one guild's record and roster, including last session stamps. | `guild info Oracion` |
| `guild log <guild-name>` | Show the newest 20 record entries with type bytes and arguments. | `guild log Oracion` |
| `account list` | List accounts and Game Master roles. | `ac list` |
| `account create <username> [gm]` | Create an account (password prompted). | `account create Alice` |
| `account password <username>` | Change a password and disconnect active sessions. | `ac password Alice` |
| `account check <username>` | Verify a password at the prompt. | `ac check Alice` |
| `account gm <username> [true\|false]` | Toggle or set the Game Master role. | `ac gm Alice true` |
| `account delete <username>` | Delete an account and its knights after confirmation. | `account delete Alice` |
| `gm <username> [true\|false]` | Toggle or set the Game Master role. | `gm Alice` |
| `knight list <username>` | List an account's saved knights. | `knight list Alice` |
| `knight info <username> <knight-name>` | Show a knight's identity, balances, and inventory. | `knight info Alice Jane` |
| `knight delete <username> <knight-name>` | Delete a knight after exact-name confirmation. | `knight delete Alice Jane` |
| `rank <knight-name> <1-10> <subrank 1-4>` | Set saved mission rank without awarding missions or items. | `rank Jane 10 3` |
| `prestige <knight-name> <total>` | Set a saved nonnegative prestige total. | `prestige Jane 5000` |
| `grant <knight-name> <crowns\|energy> <signed-amount>` | Add/subtract currency atomically (overflow/underflow refused). | `grant Jane crowns -25` |
| `set <knight-name> <crowns\|energy> <balance>` | Set an absolute balance (`0–2147483647`). | `set Jane crowns 5000` |
| `currency give <username> <knight-name> <crowns\|energy> <amount>` | Add currency to a knight. | `currency give Alice Jane crowns 100` |
| `currency withdraw <username> <knight-name> <crowns\|energy> <amount>` | Withdraw currency (cannot go negative). | `currency withdraw Alice Jane energy 5` |
| `items [search \| category <type> \| info <reference>] [--page N]` | Search and inspect names, aliases, stock IDs, references, and availability. | `items Proto Sword` |
| `monsters [filter] [--page N]` | List deployed monster type IDs, native configs, and whether spawning is implemented. | `monsters slime` |
| `giveitem <knight-name> <1-20> <catalogue ID or exact item config>` | Grant unequipped items by knight name (account-qualified form also works). | `giveitem Jane 2 Weapon/Sword/Proto Sword` |
| `start` | Start the stopped game listener. | `start` |
| `stop` | Stop the game listener (ends the process when WebUI is disabled). | `stop` |
| `restart` | Restart the game listener and disconnect clients. | `restart` |
| `shutdown` | Shut down the server process after exact confirmation. | `shutdown` |
| `webui` | Print the secret admin URL(s) to the local console only. | `webui` |
| `webui list` | List separate WebUI accounts and roles. | `webui list` |
| `webui user <username> <VIEWER\|MODERATOR\|ADMINISTRATOR>` | Create or recover a WebUI account (password prompted). | `webui user operator ADMINISTRATOR` |
| `webui password <username>` | Reset a WebUI password and revoke its sessions. | `webui password operator` |
| `webui revoke <username>` | Revoke WebUI access after exact-username confirmation. | `webui revoke operator` |

`stop` controls the game listener; only `shutdown` ends the process (except when WebUI is disabled, where `stop` also exits).
