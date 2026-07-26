package com.example.restartcountdown;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;

/**
 * BossBarとカウントダウン終了時の処理を管理します。
 *
 * <p>BukkitScheduler#runTaskTimerを使用した同期タスクなので、
 * BossBar更新、kick、teleportはサーバーのメインスレッド上で実行されます。</p>
 */
public final class CountdownManager implements Listener {

    /** 終了時に非OPプレイヤーへ行う動作です。 */
    public enum EndAction {
        KICK,
        TELEPORT
    }

    private static final String KICK_MESSAGE =
            "サーバー再起動のため一時的に切断されました";

    private final Main plugin;
    private final EntryLockManager entryLockManager;
    private final MovementLockManager movementLockManager;

    private BossBar bossBar;
    private BukkitTask countdownTask;
    private int initialSeconds;
    private int remainingSeconds;
    private long postActionMinutes;
    private String reason;
    private EndAction endAction;
    private Location teleportDestination;

    public CountdownManager(
            Main plugin,
            EntryLockManager entryLockManager,
            MovementLockManager movementLockManager
    ) {
        this.plugin = plugin;
        this.entryLockManager = entryLockManager;
        this.movementLockManager = movementLockManager;
    }

    /**
     * 指定内容でカウントダウンを開始します。
     *
     * @param seconds カウントダウン秒数
     * @param postActionMinutes KICK時は入場禁止分、TELEPORT時は移動禁止分
     * @param reason BossBarに表示する理由
     * @param endAction 終了時動作
     * @param teleportDestination TELEPORT時の移動先。KICK時はnull
     */
    public void startCountdown(
            int seconds,
            long postActionMinutes,
            String reason,
            EndAction endAction,
            Location teleportDestination
    ) {
        // 二重実行を避けるため、既存タスクとBossBarを先に削除します。
        stopCountdown();

        if (seconds <= 0) {
            throw new IllegalArgumentException("カウントダウン秒数は1以上である必要があります。");
        }
        if (postActionMinutes < 0L) {
            throw new IllegalArgumentException("終了後の制限時間は0以上である必要があります。");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("理由が必要です。");
        }
        if (endAction == EndAction.TELEPORT && teleportDestination == null) {
            throw new IllegalArgumentException("TELEPORTには移動先が必要です。");
        }

        this.initialSeconds = seconds;
        this.remainingSeconds = seconds;
        this.postActionMinutes = postActionMinutes;
        this.reason = reason;
        this.endAction = endAction;
        this.teleportDestination = teleportDestination == null
                ? null
                : teleportDestination.clone();

        bossBar = Bukkit.createBossBar(
                createBossBarTitle(remainingSeconds),
                BarColor.RED,
                BarStyle.SOLID
        );
        bossBar.setProgress(1.0D);
        bossBar.setVisible(true);

        // コマンド実行時点でオンラインの全プレイヤーへ表示します。
        for (Player player : Bukkit.getOnlinePlayers()) {
            bossBar.addPlayer(player);
        }

        /*
         * 20tick後に最初の減算を行い、以後20tickごとに実行します。
         * runTaskTimerは同期実行なのでBukkit APIを安全に操作できます。
         */
        countdownTask = Bukkit.getScheduler().runTaskTimer(
                plugin,
                this::tick,
                20L,
                20L
        );
    }

    /** 1秒ごとのカウントダウン処理です。 */
    private void tick() {
        remainingSeconds--;

        if (remainingSeconds <= 0) {
            remainingSeconds = 0;
            updateBossBar();
            finishCountdown();
            return;
        }

        updateBossBar();
    }

    /** 現在の残り秒数と進捗をBossBarへ反映します。 */
    private void updateBossBar() {
        if (bossBar == null) {
            return;
        }

        bossBar.setTitle(createBossBarTitle(remainingSeconds));

        // BossBarの進捗は0.0～1.0の範囲で指定します。
        double progress = (double) remainingSeconds / (double) initialSeconds;
        progress = Math.max(0.0D, Math.min(1.0D, progress));
        bossBar.setProgress(progress);

        // 残り時間が短くなるほど警告色に変えます。
        if (remainingSeconds <= 10) {
            bossBar.setColor(BarColor.RED);
        } else if (remainingSeconds <= 30) {
            bossBar.setColor(BarColor.YELLOW);
        } else {
            bossBar.setColor(BarColor.GREEN);
        }
    }

    /** 0秒になったとき、設定された終了時動作を実行します。 */
    private void finishCountdown() {
        cancelTask();

        if (endAction == EndAction.KICK) {
            finishKickAction();
        } else {
            finishTeleportAction();
        }

        removeBossBar();

        String actionText = endAction == EndAction.KICK ? "kick" : "teleport";
        String restrictionText = endAction == EndAction.KICK
                ? "入場禁止=" + postActionMinutes + "分"
                : "移動禁止=" + postActionMinutes + "分";
        plugin.getLogger().info(
                "カウントダウンが終了しました。理由=" + reason
                        + ", 動作=" + actionText
                        + ", " + restrictionText
        );

        resetState();
    }

    /** KICKモードでは、指定時間だけ入場禁止にして非OPを切断します。 */
    private void finishKickAction() {
        // kick直後の再接続も拒否できるよう、先に入場禁止状態を保存します。
        entryLockManager.startLock(postActionMinutes, reason);

        for (Player player : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            if (!player.isOp()) {
                player.kickPlayer(KICK_MESSAGE);
            }
        }
    }

    /** TPモードでは、入場禁止にせず指定座標へ移動してその場に固定します。 */
    private void finishTeleportAction() {
        Location destination = teleportDestination.clone();

        for (Player player : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            if (player.isOp()) {
                continue;
            }

            // 過去の移動制限が残っていても今回のTPを行えるよう、先に解除します。
            movementLockManager.clearLock(player.getUniqueId());
            boolean teleported = movementLockManager.teleportIgnoringLock(
                    player,
                    destination
            );

            if (!teleported) {
                plugin.getLogger().warning(
                        player.getName() + "を指定座標へテレポートできませんでした。"
                );
                continue;
            }

            // 実際のテレポート後の座標を固定点として保存します。
            movementLockManager.startLock(
                    player,
                    player.getLocation(),
                    postActionMinutes,
                    reason
            );
        }
    }

    /** 実行中のカウントダウンを停止し、BossBarを削除します。 */
    public void stopCountdown() {
        cancelTask();
        removeBossBar();
        resetState();
    }

    private void cancelTask() {
        if (countdownTask != null) {
            countdownTask.cancel();
            countdownTask = null;
        }
    }

    private void removeBossBar() {
        if (bossBar != null) {
            bossBar.removeAll();
            bossBar.setVisible(false);
            bossBar = null;
        }
    }

    private void resetState() {
        initialSeconds = 0;
        remainingSeconds = 0;
        postActionMinutes = 0L;
        reason = null;
        endAction = null;
        teleportDestination = null;
    }

    /** @return カウントダウン実行中ならtrue */
    public boolean isRunning() {
        return countdownTask != null && !countdownTask.isCancelled();
    }

    /** カウントダウン中に参加したプレイヤーにもBossBarを追加します。 */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (isRunning() && bossBar != null) {
            bossBar.addPlayer(event.getPlayer());
        }
    }

    private String createBossBarTitle(int seconds) {
        return reason + " | 実行まで: " + formatTime(seconds);
    }

    /** 秒数をMM:SSまたはH:MM:SS形式へ変換します。 */
    private String formatTime(int totalSeconds) {
        int hours = totalSeconds / 3600;
        int minutes = (totalSeconds % 3600) / 60;
        int seconds = totalSeconds % 60;

        if (hours > 0) {
            return String.format("%d:%02d:%02d", hours, minutes, seconds);
        }

        return String.format("%02d:%02d", minutes, seconds);
    }
}
