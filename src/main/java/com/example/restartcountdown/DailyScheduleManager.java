package com.example.restartcountdown;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.DateTimeException;
import java.util.Locale;

/**
 * 毎日の定期カウントダウンを日本時間などの実時刻基準で管理します。
 *
 * <p>24時間固定tickの繰り返しではなく、毎回次の実行日時を計算するため、
 * サーバーラグやプラグイン再読み込みによる時刻ずれを抑えます。</p>
 */
public final class DailyScheduleManager {

    private final Main plugin;
    private final CountdownManager countdownManager;
    private BukkitTask scheduledTask;

    public DailyScheduleManager(Main plugin, CountdownManager countdownManager) {
        this.plugin = plugin;
        this.countdownManager = countdownManager;
    }

    /** 設定を読み、必要なら実行中の時間帯を復元して次回実行を予約します。 */
    public void start() {
        stop();

        if (!plugin.getConfig().getBoolean("scheduled-countdown.enabled", true)) {
            plugin.getLogger().info("毎日の定期カウントダウンは無効です。");
            return;
        }

        ScheduleSettings settings = readSettings();
        if (settings == null) {
            return;
        }

        ZonedDateTime now = ZonedDateTime.now(settings.zoneId());
        ZonedDateTime todayStart = now.toLocalDate()
                .atTime(settings.startTime())
                .atZone(settings.zoneId());
        ZonedDateTime todayEnd = todayStart.plusSeconds(settings.countdownSeconds());

        // 2:45～3:00の途中でプラグインが有効化された場合は、残り時間から再開します。
        if (!now.isBefore(todayStart) && now.isBefore(todayEnd)) {
            long remaining = Math.max(
                    1L,
                    (Duration.between(now, todayEnd).toMillis() + 999L) / 1000L
            );
            startScheduledCountdown(settings, Math.toIntExact(remaining));
            scheduleAt(settings, todayStart.plusDays(1));
            return;
        }

        ZonedDateTime nextStart = now.isBefore(todayStart)
                ? todayStart
                : todayStart.plusDays(1);
        scheduleAt(settings, nextStart);
    }

    public void stop() {
        if (scheduledTask != null) {
            scheduledTask.cancel();
            scheduledTask = null;
        }
    }

    /** config再読み込み後などに予約を作り直します。 */
    public void restart() {
        start();
    }

    private void scheduleAt(ScheduleSettings settings, ZonedDateTime target) {
        ZonedDateTime now = ZonedDateTime.now(settings.zoneId());
        long delayMillis = Math.max(0L, Duration.between(now, target).toMillis());
        long delayTicks = Math.max(1L, (delayMillis + 49L) / 50L);

        scheduledTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            ScheduleSettings latest = readSettings();
            if (latest != null
                    && plugin.getConfig().getBoolean("scheduled-countdown.enabled", true)) {
                startScheduledCountdown(latest, latest.countdownSeconds());
                scheduleAt(
                        latest,
                        ZonedDateTime.now(latest.zoneId())
                                .toLocalDate()
                                .plusDays(1)
                                .atTime(latest.startTime())
                                .atZone(latest.zoneId())
                );
            }
        }, delayTicks);

        plugin.getLogger().info(
                "次回の定期カウントダウン: " + target
                        + "（" + settings.countdownSeconds() + "秒間）"
        );
    }

    private void startScheduledCountdown(ScheduleSettings settings, int seconds) {
        CountdownManager.EndAction action = settings.action();
        Location destination = null;

        if (action == CountdownManager.EndAction.TELEPORT) {
            destination = readTeleportDestination();
            if (destination == null) {
                plugin.getLogger().severe(
                        "定期カウントダウンのTP先が不正なため、今回は開始しません。"
                );
                return;
            }
        }

        if (countdownManager.isRunning()) {
            plugin.getLogger().warning(
                    "定期カウントダウン開始時刻になったため、既存のカウントダウンを置き換えます。"
            );
        }

        countdownManager.startCountdown(
                seconds,
                settings.postActionMinutes(),
                settings.reason(),
                action,
                destination
        );
        plugin.getLogger().info("毎日の定期カウントダウンを開始しました。");
    }

    private ScheduleSettings readSettings() {
        try {
            String zoneName = plugin.getConfig().getString(
                    "scheduled-countdown.timezone",
                    "Asia/Tokyo"
            );
            ZoneId zoneId = ZoneId.of(zoneName == null ? "Asia/Tokyo" : zoneName);

            int hour = plugin.getConfig().getInt("scheduled-countdown.hour", 2);
            int minute = plugin.getConfig().getInt("scheduled-countdown.minute", 45);
            LocalTime startTime = LocalTime.of(hour, minute);

            int seconds = plugin.getConfig().getInt(
                    "scheduled-countdown.countdown-seconds",
                    900
            );
            if (seconds <= 0) {
                throw new IllegalArgumentException("countdown-secondsは1以上である必要があります。");
            }

            long postActionMinutes = plugin.getConfig().getLong(
                    "scheduled-countdown.post-action-minutes",
                    0L
            );
            if (postActionMinutes < 0L) {
                throw new IllegalArgumentException("post-action-minutesは0以上である必要があります。");
            }

            String reason = plugin.getConfig().getString(
                    "scheduled-countdown.reason",
                    "定期再起動のため"
            );
            if (reason == null || reason.isBlank()) {
                reason = "定期再起動のため";
            }

            String actionName = plugin.getConfig().getString(
                    "scheduled-countdown.action",
                    "KICK"
            );
            CountdownManager.EndAction action = CountdownManager.EndAction.valueOf(
                    (actionName == null ? "KICK" : actionName).toUpperCase(Locale.ROOT)
            );

            return new ScheduleSettings(
                    zoneId,
                    startTime,
                    seconds,
                    postActionMinutes,
                    reason,
                    action
            );
        } catch (DateTimeException | IllegalArgumentException exception) {
            plugin.getLogger().severe(
                    "定期カウントダウン設定が不正です: " + exception.getMessage()
            );
            return null;
        }
    }

    private Location readTeleportDestination() {
        String worldName = plugin.getConfig().getString(
                "scheduled-countdown.teleport.world",
                "world"
        );
        World world = worldName == null ? null : Bukkit.getWorld(worldName);
        if (world == null) {
            plugin.getLogger().severe("定期TP先ワールドが見つかりません: " + worldName);
            return null;
        }

        double x = plugin.getConfig().getDouble("scheduled-countdown.teleport.x", 0.0D);
        double y = plugin.getConfig().getDouble("scheduled-countdown.teleport.y", 100.0D);
        double z = plugin.getConfig().getDouble("scheduled-countdown.teleport.z", 0.0D);

        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            plugin.getLogger().severe("定期TP先座標には有限の数値を指定してください。");
            return null;
        }

        return new Location(world, x, y, z);
    }

    private record ScheduleSettings(
            ZoneId zoneId,
            LocalTime startTime,
            int countdownSeconds,
            long postActionMinutes,
            String reason,
            CountdownManager.EndAction action
    ) {
    }
}
