package com.example.restartcountdown;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;

/**
 * 非OPプレイヤーの一時的な入場禁止を管理します。
 *
 * <p>終了時刻をUNIX時刻（ミリ秒）としてconfig.ymlへ保存するため、
 * サーバーやプラグインを再起動しても入場禁止時間が維持されます。</p>
 */
public final class EntryLockManager implements Listener {

    private static final String CONFIG_UNTIL = "entry-lock.until-epoch-millis";
    private static final String CONFIG_REASON = "entry-lock.reason";

    private final Main plugin;

    // PlayerLoginEventと管理コマンドから参照されます。
    // どちらも通常はメインスレッドですが、可視性を明確にするためvolatileにします。
    private volatile long lockedUntilEpochMillis;
    private volatile String reason = "サーバーメンテナンスのため";

    public EntryLockManager(Main plugin) {
        this.plugin = plugin;
    }

    /** config.ymlから入場禁止状態を復元します。 */
    public void loadFromConfig() {
        lockedUntilEpochMillis = plugin.getConfig().getLong(CONFIG_UNTIL, 0L);
        reason = plugin.getConfig().getString(
                CONFIG_REASON,
                "サーバーメンテナンスのため"
        );

        if (reason == null || reason.isBlank()) {
            reason = "サーバーメンテナンスのため";
        }

        // 保存済みの期限が過ぎていれば設定を掃除します。
        if (lockedUntilEpochMillis > 0L
                && lockedUntilEpochMillis <= System.currentTimeMillis()) {
            clearLock();
        }
    }

    /**
     * 指定分数の入場禁止を開始します。
     *
     * @param minutes 0なら入場禁止を設定しない
     * @param reason 入場禁止理由
     */
    public void startLock(long minutes, String reason) {
        if (minutes <= 0L) {
            clearLock();
            return;
        }

        long durationMillis = Math.multiplyExact(minutes, 60_000L);
        lockedUntilEpochMillis = Math.addExact(
                System.currentTimeMillis(),
                durationMillis
        );
        this.reason = reason;

        saveState();
    }

    /** 入場禁止を解除し、保存状態も削除します。 */
    public void clearLock() {
        lockedUntilEpochMillis = 0L;
        reason = "サーバーメンテナンスのため";
        saveState();
    }

    /** @return 現在入場禁止中ならtrue */
    public boolean isLocked() {
        long until = lockedUntilEpochMillis;
        if (until <= 0L) {
            return false;
        }

        if (until <= System.currentTimeMillis()) {
            clearLock();
            return false;
        }

        return true;
    }

    /**
     * 非OPプレイヤーをログイン段階で拒否します。
     * OPはメンテナンス作業のため入場できます。
     */
    @EventHandler
    public void onPlayerLogin(PlayerLoginEvent event) {
        if (event.getPlayer().isOp() || !isLocked()) {
            return;
        }

        event.disallow(
                PlayerLoginEvent.Result.KICK_OTHER,
                createLoginDeniedMessage()
        );
    }

    private String createLoginDeniedMessage() {
        long remainingMillis = Math.max(
                0L,
                lockedUntilEpochMillis - System.currentTimeMillis()
        );

        // 1秒未満の端数を切り上げて表示します。
        long remainingSeconds = (remainingMillis + 999L) / 1000L;

        return "サーバー再起動のため一時的に接続できません"
                + "\n理由: " + reason
                + "\n再接続可能まで: " + formatTime(remainingSeconds);
    }

    private String formatTime(long totalSeconds) {
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;

        if (hours > 0L) {
            return String.format("%d:%02d:%02d", hours, minutes, seconds);
        }

        return String.format("%02d:%02d", minutes, seconds);
    }

    private void saveState() {
        plugin.getConfig().set(CONFIG_UNTIL, lockedUntilEpochMillis);
        plugin.getConfig().set(CONFIG_REASON, reason);
        plugin.saveConfig();
    }
}
