RestartCountdown 1.2.0A BossBar countdown management plugin for Spigot 1.21.1 / Paper 1.21.1.RequirementsJava 21
Spigot 1.21.1 or Paper 1.21.1

Main FeaturesDisplays reason and remaining time on the BossBar, updating every second.
KICK mode: At the end of the countdown, kicks all non-OP players and prevents them from rejoining for a specified number of minutes.
TP mode: At the end of the countdown, teleports all non-OP players to specified coordinates and prevents them from moving away for a specified number of minutes.
Players can still look around (change camera angle) while movement is restricted.
Restricts walking, jumping, knockback, portal usage, and teleportation to other worlds/locations during the movement restriction period.
If a player reconnects while movement-restricted, they will be returned to the fixed position.
Saves join-ban and movement-restriction states to config.yml.
Automatically starts a daily countdown at 2:45 JST for 15 minutes.
OP players are completely exempt from kicks, teleports, join bans, and movement restrictions.
Players who join mid-countdown will also see the BossBar.

CommandsKICK Mode

/restartcountdown kick <seconds> <ban-minutes> <reason...>

Example: Kick non-OP players after 60 seconds and ban rejoining for 5 minutes:

/restartcountdown kick 60 5 Resource update in progress

TP Mode

/restartcountdown tp <seconds> <freeze-minutes> <world> <x> <y> <z> <reason...>

Example: Teleport non-OP players to world 0,100,0 after 30 seconds and freeze them for 5 minutes:

/restartcountdown tp 30 5 world 0 100 0 Applying plugin updates

Note: In TP mode, the second argument is the movement freeze time (not join ban time). Setting it to 0 will only perform the teleport without applying any movement restriction.
Management Commands/restartcountdown cancel — Cancels the currently running countdown.
/restartcountdown unlock — Removes the KICK mode join ban.
/restartcountdown unfreeze — Removes movement restrictions from all players.
/restartcountdown reload — Reloads config.yml and reschedules the daily countdown.

Daily Scheduled CountdownBy default, it starts a 900-second (15-minute) countdown every day at 2:45 JST and kicks non-OP players at 3:00 JST.Configuration example (KICK):yaml

scheduled-countdown:
  enabled: true
  timezone: "Asia/Tokyo"
  hour: 2
  minute: 45
  countdown-seconds: 900
  reason: "Regular server restart"
  action: "KICK"
  post-action-minutes: 0

For TP mode:yaml

scheduled-countdown:
  action: "TELEPORT"
  post-action-minutes: 5
  teleport:
    world: "world"
    x: 0.0
    y: 100.0
    z: 0.0

After changing the settings, restart the server or use /restartcountdown reload.If the server or plugin is started between 2:45 and 3:00 JST, it will automatically resume the countdown based on the remaining time until 3:00.Important NotesThis plugin only handles the countdown, BossBar display, kicking, and teleporting. It does not stop or start the server process itself.
Please configure your actual server restart (via control panel or restart script) to occur at 3:00 JST.Building with Mavenbash

mvn clean package

Output: target/RestartCountdown-1.2.0.jar

