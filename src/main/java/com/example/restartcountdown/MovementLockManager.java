package com.example.restartcountdown;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * TPモード終了後のプレイヤー移動制限を管理します。
 *
 * <p>制限中は指定座標から位置を変えられませんが、視点の向きは変更できます。
 * 制限状態はconfig.ymlへ保存されるため、再接続やプラグイン再読み込み後も
 * 残り時間内であれば指定座標へ戻されます。</p>
 */
public final class MovementLockManager implements Listener {

    private static final String CONFIG_ROOT = "movement-locks";

    private final Main plugin;
    private final Map<UUID, MovementLock> locks = new HashMap<>();
    private final Set<UUID> teleportBypass = new HashSet<>();
    private BukkitTask cleanupTask;

    public MovementLockManager(Main plugin) {
        this.plugin = plugin;
    }

    /** 保存済みの移動制限を復元し、期限監視タスクを開始します。 */
    public void start() {
        loadFromConfig();
        cleanupTask = Bukkit.getScheduler().runTaskTimer(
                plugin,
                this::removeExpiredLocks,
                20L,
                20L
        );

        // /reloadなどでプラグインが再有効化された場合も、オンライン中の対象者を戻します。
        Bukkit.getScheduler().runTask(plugin, this::restoreOnlinePlayers);
    }

    /** タスクを停止し、現在の状態を保存します。 */
    public void stop() {
        if (cleanupTask != null) {
            cleanupTask.cancel();
            cleanupTask = null;
        }
        saveAll();
    }

    /**
     * プレイヤーを指定位置に固定します。
     *
     * @param player 対象プレイヤー
     * @param anchor 固定先
     * @param minutes 固定する分数。0以下なら固定しない
     * @param reason 理由
     */
    public void startLock(Player player, Location anchor, long minutes, String reason) {
        clearLock(player.getUniqueId(), false);

        if (minutes <= 0L) {
            saveAll();
            return;
        }

        long durationMillis = Math.multiplyExact(minutes, 60_000L);
        long until = Math.addExact(System.currentTimeMillis(), durationMillis);
        Location safeAnchor = normalizeAnchor(anchor);

        locks.put(
                player.getUniqueId(),
                new MovementLock(until, safeAnchor, reason)
        );
        saveAll();

        player.sendMessage("§e" + minutes + "分間、指定座標から移動できません。");
    }

    /** 指定プレイヤーの移動制限を解除します。 */
    public void clearLock(UUID playerId) {
        clearLock(playerId, true);
    }

    private void clearLock(UUID playerId, boolean save) {
        locks.remove(playerId);
        teleportBypass.remove(playerId);
        if (save) {
            saveAll();
        }
    }

    /** 全プレイヤーの移動制限を解除します。 */
    public int clearAllLocks() {
        int count = locks.size();
        locks.clear();
        teleportBypass.clear();
        saveAll();
        return count;
    }

    /** @return 現在1人以上が移動制限中ならtrue */
    public boolean hasActiveLocks() {
        removeExpiredLocks();
        return !locks.isEmpty();
    }

    /**
     * 歩行・ジャンプ・ノックバックなどによる位置変更を固定座標へ戻します。
     * PlayerTeleportEventは別ハンドラーで処理します。
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent) {
            return;
        }

        Player player = event.getPlayer();
        MovementLock lock = getActiveLock(player);
        if (lock == null || event.getTo() == null) {
            return;
        }

        Location to = event.getTo();
        Location anchor = lock.anchor();

        if (samePosition(to, anchor)) {
            return;
        }

        // 座標だけ固定し、yaw/pitchは移動先の値を使って視点変更を許可します。
        Location corrected = anchor.clone();
        corrected.setYaw(to.getYaw());
        corrected.setPitch(to.getPitch());
        event.setTo(corrected);
    }

    /** コマンド、ポータルなどによる別座標へのテレポートを拒否します。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();

        if (teleportBypass.contains(playerId)) {
            return;
        }

        MovementLock lock = getActiveLock(player);
        if (lock == null || event.getTo() == null) {
            return;
        }

        if (!samePosition(event.getTo(), lock.anchor())) {
            event.setCancelled(true);
            player.sendMessage("§c現在は指定座標から移動できません。");
        }
    }

    /** 再接続した対象者を固定座標へ戻します。 */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        MovementLock lock = getActiveLock(player);
        if (lock == null) {
            return;
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            MovementLock current = getActiveLock(player);
            if (current != null && player.isOnline()) {
                teleportIgnoringLock(player, current.anchor());
                player.sendMessage("§e移動制限中のため、指定座標へ戻されました。");
            }
        });
    }

    /** 制限中に死亡した場合も固定座標で復活させます。 */
    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        MovementLock lock = getActiveLock(event.getPlayer());
        if (lock != null) {
            event.setRespawnLocation(lock.anchor().clone());
        }
    }

    /** 初回TPや再接続時の復元だけはテレポート制限を一時的に回避します。 */
    public boolean teleportIgnoringLock(Player player, Location destination) {
        UUID playerId = player.getUniqueId();
        teleportBypass.add(playerId);
        try {
            return player.teleport(destination.clone());
        } finally {
            teleportBypass.remove(playerId);
        }
    }

    private MovementLock getActiveLock(Player player) {
        // OPはメンテナンス作業を行えるよう移動制限を受けません。
        if (player.isOp()) {
            return null;
        }

        UUID playerId = player.getUniqueId();
        MovementLock lock = locks.get(playerId);
        if (lock == null) {
            return null;
        }

        if (lock.untilEpochMillis() <= System.currentTimeMillis()) {
            clearLock(playerId);
            player.sendMessage("§a移動制限が解除されました。");
            return null;
        }

        return lock;
    }

    private void removeExpiredLocks() {
        long now = System.currentTimeMillis();
        boolean changed = false;

        var iterator = locks.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, MovementLock> entry = iterator.next();
            if (entry.getValue().untilEpochMillis() > now) {
                continue;
            }

            UUID playerId = entry.getKey();
            iterator.remove();
            teleportBypass.remove(playerId);
            changed = true;

            Player player = Bukkit.getPlayer(playerId);
            if (player != null && player.isOnline()) {
                player.sendMessage("§a移動制限が解除されました。");
            }
        }

        if (changed) {
            saveAll();
        }
    }

    private void restoreOnlinePlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            MovementLock lock = getActiveLock(player);
            if (lock != null) {
                teleportIgnoringLock(player, lock.anchor());
            }
        }
    }

    private void loadFromConfig() {
        locks.clear();
        ConfigurationSection root = plugin.getConfig().getConfigurationSection(CONFIG_ROOT);
        if (root == null) {
            return;
        }

        long now = System.currentTimeMillis();
        for (String key : root.getKeys(false)) {
            try {
                UUID playerId = UUID.fromString(key);
                ConfigurationSection section = root.getConfigurationSection(key);
                if (section == null) {
                    continue;
                }

                long until = section.getLong("until-epoch-millis", 0L);
                if (until <= now) {
                    continue;
                }

                String worldName = section.getString("world");
                World world = worldName == null ? null : Bukkit.getWorld(worldName);
                if (world == null) {
                    plugin.getLogger().warning(
                            "移動制限を復元できません。ワールドが見つかりません: " + worldName
                    );
                    continue;
                }

                Location anchor = new Location(
                        world,
                        section.getDouble("x"),
                        section.getDouble("y"),
                        section.getDouble("z"),
                        (float) section.getDouble("yaw"),
                        (float) section.getDouble("pitch")
                );
                String reason = section.getString("reason", "サーバーメンテナンスのため");
                locks.put(playerId, new MovementLock(until, anchor, reason));
            } catch (IllegalArgumentException exception) {
                plugin.getLogger().warning("不正な移動制限データを無視しました: " + key);
            }
        }

        // 期限切れや不正データを設定ファイルから掃除します。
        saveAll();
    }

    private void saveAll() {
        plugin.getConfig().set(CONFIG_ROOT, null);

        for (Map.Entry<UUID, MovementLock> entry : locks.entrySet()) {
            String path = CONFIG_ROOT + "." + entry.getKey();
            MovementLock lock = entry.getValue();
            Location anchor = lock.anchor();

            plugin.getConfig().set(path + ".until-epoch-millis", lock.untilEpochMillis());
            plugin.getConfig().set(path + ".world", anchor.getWorld().getName());
            plugin.getConfig().set(path + ".x", anchor.getX());
            plugin.getConfig().set(path + ".y", anchor.getY());
            plugin.getConfig().set(path + ".z", anchor.getZ());
            plugin.getConfig().set(path + ".yaw", anchor.getYaw());
            plugin.getConfig().set(path + ".pitch", anchor.getPitch());
            plugin.getConfig().set(path + ".reason", lock.reason());
        }

        plugin.saveConfig();
    }

    private Location normalizeAnchor(Location location) {
        if (location.getWorld() == null) {
            throw new IllegalArgumentException("移動制限座標にはワールドが必要です。");
        }
        return location.clone();
    }

    private boolean samePosition(Location first, Location second) {
        return first.getWorld() == second.getWorld()
                && Double.compare(first.getX(), second.getX()) == 0
                && Double.compare(first.getY(), second.getY()) == 0
                && Double.compare(first.getZ(), second.getZ()) == 0;
    }

    private record MovementLock(
            long untilEpochMillis,
            Location anchor,
            String reason
    ) {
    }
}
