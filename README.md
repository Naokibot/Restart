RestartCountdown 1.2.0ABossBar Countdown Management Plugin for Spigot 1.21.1 / Paper 1.21.1Requirements  Java 21  
Spigot 1.21.1 or Paper 1.21.1

Main FeaturesDisplays the countdown reason and remaining time on the BossBar, updating every second.
KICK Mode: At the end of the countdown, kicks all non-OP players and prevents them from rejoining for a specified number of minutes.
TP Mode: At the end of the countdown, teleports all non-OP players to specified coordinates and restricts their movement for a specified number of minutes.Players can still look around (change camera angle) while movement is restricted.
Restricts walking, jumping, knockback, portal usage, and teleportation to other worlds or locations.
If a player reconnects during the movement restriction, they will automatically be returned to the fixed position.

Saves join-ban and movement-restriction states to config.yml.
Automatically starts a daily 15-minute countdown at 2:45 JST (default).
OP players are completely exempt from kicks, teleports, join bans, and movement restrictions.
Players who join during an active countdown will also see the BossBar.

CommandsKICK Mode

/restartcountdown kick <seconds> <ban-minutes> <reason...>

Example:

/restartcountdown kick 60 5 Resource update in progress

TP Mode

/restartcountdown tp <seconds> <freeze-minutes> <world> <x> <y> <z> <reason...>

Example:

/restartcountdown tp 30 5 world 0 100 0 Applying plugin updates

※ If you set <freeze-minutes> to 0, only the teleport will be performed without any movement restriction.Management Commands/restartcountdown cancel — Cancels the currently running countdown.
/restartcountdown unlock — Removes the join ban (KICK mode).
/restartcountdown unfreeze — Removes movement restrictions from all players.
/restartcountdown reload — Reloads config.yml and reschedules the daily countdown.

Scheduled Daily Countdown (Default)Every day at 2:45 JST, a 900-second (15-minute) countdown automatically starts, and kicks non-OP players at 3:00 JST.config.yml Example (KICK Mode)yaml

scheduled-countdown:
  enabled: true
  timezone: "Asia/Tokyo"
  hour: 2
  minute: 45
  countdown-seconds: 900
  reason: "Regular server restart"
  action: "KICK"
  post-action-minutes: 5

For TP Modeyaml

  action: "TELEPORT"
  post-action-minutes: 5
  teleport:
    world: "world"
    x: 0.0
    y: 100.0
    z: 0.0

After changing the settings, run /restartcountdown reload or restart the server.Important NotesThis plugin only handles the countdown display, kicking, and teleporting. It does not stop or start the server process itself.
Please configure your actual server restart (via control panel or restart script) to occur at 3:00 JST.

Building with Mavenbash

mvn clean package

Output file: target/RestartCountdown-1.2.0.jar

