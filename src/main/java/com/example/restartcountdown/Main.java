package com.example.restartcountdown;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * RestartCountdownのエントリーポイントです。
 *
 * <p>コマンド解析、各管理クラスの初期化、イベント登録、
 * 毎日の定期カウントダウン予約を行います。</p>
 */
public final class Main extends JavaPlugin implements CommandExecutor, TabCompleter {

    private static final int MAX_REASON_LENGTH = 80;

    private CountdownManager countdownManager;
    private EntryLockManager entryLockManager;
    private MovementLockManager movementLockManager;
    private DailyScheduleManager dailyScheduleManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        entryLockManager = new EntryLockManager(this);
        movementLockManager = new MovementLockManager(this);
        countdownManager = new CountdownManager(
                this,
                entryLockManager,
                movementLockManager
        );
        dailyScheduleManager = new DailyScheduleManager(this, countdownManager);

        PluginCommand restartCommand = getCommand("restartcountdown");
        if (restartCommand == null) {
            getLogger().severe("plugin.ymlにrestartcountdownコマンドが登録されていません。");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        restartCommand.setExecutor(this);
        restartCommand.setTabCompleter(this);

        getServer().getPluginManager().registerEvents(countdownManager, this);
        getServer().getPluginManager().registerEvents(entryLockManager, this);
        getServer().getPluginManager().registerEvents(movementLockManager, this);

        entryLockManager.loadFromConfig();
        movementLockManager.start();
        dailyScheduleManager.start();

        getLogger().info("RestartCountdown v1.2.0を有効化しました。");
    }

    @Override
    public void onDisable() {
        if (dailyScheduleManager != null) {
            dailyScheduleManager.stop();
        }
        if (countdownManager != null) {
            countdownManager.stopCountdown();
        }
        if (movementLockManager != null) {
            movementLockManager.stop();
        }

        getLogger().info("RestartCountdownを無効化しました。");
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {
        // plugin.ymlのpermissionに加え、コード側でもOPか確認します。
        if (!sender.isOp()) {
            sender.sendMessage("§cこのコマンドはOPのみ実行できます。");
            return true;
        }

        if (args.length == 0) {
            sendUsage(sender);
            return true;
        }

        String subCommand = args[0].toLowerCase(Locale.ROOT);

        switch (subCommand) {
            case "kick" -> handleKickCommand(sender, args);
            case "tp", "teleport" -> handleTeleportCommand(sender, args);
            case "cancel" -> handleCancelCommand(sender);
            case "unlock" -> handleUnlockCommand(sender);
            case "unfreeze" -> handleUnfreezeCommand(sender);
            case "reload" -> handleReloadCommand(sender);
            default -> handleLegacyCommand(sender, args);
        }

        return true;
    }

    /** /restartcountdown kick <秒数> <入場禁止分> <理由...> */
    private void handleKickCommand(CommandSender sender, String[] args) {
        if (args.length < 4) {
            sender.sendMessage("§c使用方法: /restartcountdown kick <秒数> <入場禁止分> <理由...>");
            sender.sendMessage("§7例: /restartcountdown kick 60 5 資源更新のため");
            return;
        }

        Integer seconds = parsePositiveSeconds(sender, args[1]);
        Long entryLockMinutes = parseDurationMinutes(sender, args[2], "入場禁止分");
        if (seconds == null || entryLockMinutes == null) {
            return;
        }

        String reason = joinReason(args, 3);
        if (!validateReason(sender, reason)) {
            return;
        }

        startCountdown(
                sender,
                seconds,
                entryLockMinutes,
                reason,
                CountdownManager.EndAction.KICK,
                null
        );
    }

    /** /restartcountdown tp <秒数> <移動禁止分> <world> <x> <y> <z> <理由...> */
    private void handleTeleportCommand(CommandSender sender, String[] args) {
        if (args.length < 8) {
            sender.sendMessage("§c使用方法: /restartcountdown tp <秒数> <移動禁止分> <ワールド> <x> <y> <z> <理由...>");
            sender.sendMessage("§7例: /restartcountdown tp 30 5 world 0 100 0 プラグイン適用のため");
            return;
        }

        Integer seconds = parsePositiveSeconds(sender, args[1]);
        Long movementLockMinutes = parseDurationMinutes(sender, args[2], "移動禁止分");
        if (seconds == null || movementLockMinutes == null) {
            return;
        }

        World world = Bukkit.getWorld(args[3]);
        if (world == null) {
            sender.sendMessage("§cワールドが見つかりません: " + args[3]);
            return;
        }

        Double x = parseCoordinate(sender, args[4], "x");
        Double y = parseCoordinate(sender, args[5], "y");
        Double z = parseCoordinate(sender, args[6], "z");
        if (x == null || y == null || z == null) {
            return;
        }

        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            sender.sendMessage("§c座標には有限の数値を指定してください。");
            return;
        }

        String reason = joinReason(args, 7);
        if (!validateReason(sender, reason)) {
            return;
        }

        Location destination = new Location(world, x, y, z);

        startCountdown(
                sender,
                seconds,
                movementLockMinutes,
                reason,
                CountdownManager.EndAction.TELEPORT,
                destination
        );
    }

    /** 旧形式 /restartcountdown <秒数> は入場禁止なしのkickとして扱います。 */
    private void handleLegacyCommand(CommandSender sender, String[] args) {
        if (args.length != 1) {
            sendUsage(sender);
            return;
        }

        Integer seconds = parsePositiveSeconds(sender, args[0]);
        if (seconds == null) {
            sendUsage(sender);
            return;
        }

        startCountdown(
                sender,
                seconds,
                0L,
                "サーバー再起動のため",
                CountdownManager.EndAction.KICK,
                null
        );
    }

    private void handleCancelCommand(CommandSender sender) {
        if (!countdownManager.isRunning()) {
            sender.sendMessage("§e実行中のカウントダウンはありません。");
            return;
        }

        countdownManager.stopCountdown();
        sender.sendMessage("§aカウントダウンを中止しました。");
    }

    private void handleUnlockCommand(CommandSender sender) {
        if (!entryLockManager.isLocked()) {
            sender.sendMessage("§e現在、入場は禁止されていません。");
            return;
        }

        entryLockManager.clearLock();
        sender.sendMessage("§a入場禁止を解除しました。");
    }

    private void handleUnfreezeCommand(CommandSender sender) {
        int count = movementLockManager.clearAllLocks();
        if (count == 0) {
            sender.sendMessage("§e現在、移動制限中のプレイヤーはいません。");
            return;
        }

        sender.sendMessage("§a" + count + "人分の移動制限を解除しました。");
    }

    private void handleReloadCommand(CommandSender sender) {
        reloadConfig();
        entryLockManager.loadFromConfig();
        dailyScheduleManager.restart();
        sender.sendMessage("§a設定を再読み込みし、定期実行予約を更新しました。");
    }

    private void startCountdown(
            CommandSender sender,
            int seconds,
            long postActionMinutes,
            String reason,
            CountdownManager.EndAction action,
            Location destination
    ) {
        boolean wasRunning = countdownManager.isRunning();

        countdownManager.startCountdown(
                seconds,
                postActionMinutes,
                reason,
                action,
                destination
        );

        String actionText = action == CountdownManager.EndAction.KICK
                ? "kick"
                : "tp";
        String restrictionText = action == CountdownManager.EndAction.KICK
                ? "入場禁止: " + postActionMinutes + "分"
                : "移動禁止: " + postActionMinutes + "分";

        if (wasRunning) {
            sender.sendMessage("§e既存のカウントダウンを停止し、新しい設定で開始しました。");
        } else {
            sender.sendMessage("§aカウントダウンを開始しました。");
        }

        sender.sendMessage("§7秒数: " + seconds
                + " / 終了時動作: " + actionText
                + " / " + restrictionText);
        sender.sendMessage("§7理由: " + reason);

        if (destination != null) {
            sender.sendMessage("§7移動先: " + destination.getWorld().getName()
                    + " " + formatCoordinate(destination.getX())
                    + " " + formatCoordinate(destination.getY())
                    + " " + formatCoordinate(destination.getZ()));
        }
    }

    private Integer parsePositiveSeconds(CommandSender sender, String value) {
        try {
            int seconds = Integer.parseInt(value);
            if (seconds <= 0) {
                sender.sendMessage("§c秒数には1以上の整数を指定してください。");
                return null;
            }
            return seconds;
        } catch (NumberFormatException exception) {
            sender.sendMessage("§c秒数には整数を指定してください: " + value);
            return null;
        }
    }

    private Long parseDurationMinutes(
            CommandSender sender,
            String value,
            String fieldName
    ) {
        try {
            long minutes = Long.parseLong(value);
            if (minutes < 0L) {
                sender.sendMessage("§c" + fieldName + "には0以上の整数を指定してください。");
                return null;
            }

            long durationMillis = Math.multiplyExact(minutes, 60_000L);
            Math.addExact(System.currentTimeMillis(), durationMillis);
            return minutes;
        } catch (NumberFormatException exception) {
            sender.sendMessage("§c" + fieldName + "には整数を指定してください: " + value);
            return null;
        } catch (ArithmeticException exception) {
            sender.sendMessage("§c指定時間が大きすぎます。");
            return null;
        }
    }

    private Double parseCoordinate(CommandSender sender, String value, String axis) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException exception) {
            sender.sendMessage("§c" + axis + "座標には数値を指定してください: " + value);
            return null;
        }
    }

    private String joinReason(String[] args, int startIndex) {
        StringBuilder builder = new StringBuilder();
        for (int i = startIndex; i < args.length; i++) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(args[i]);
        }
        return builder.toString().trim();
    }

    private boolean validateReason(CommandSender sender, String reason) {
        if (reason.isBlank()) {
            sender.sendMessage("§cBossBarに表示する理由を指定してください。");
            return false;
        }

        if (reason.length() > MAX_REASON_LENGTH) {
            sender.sendMessage("§c理由は" + MAX_REASON_LENGTH + "文字以内で指定してください。");
            return false;
        }

        return true;
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage("§6RestartCountdown コマンド");
        sender.sendMessage("§e/restartcountdown kick <秒数> <入場禁止分> <理由...>");
        sender.sendMessage("§e/restartcountdown tp <秒数> <移動禁止分> <ワールド> <x> <y> <z> <理由...>");
        sender.sendMessage("§e/restartcountdown cancel §7- 実行中のカウントダウンを中止");
        sender.sendMessage("§e/restartcountdown unlock §7- 入場禁止を解除");
        sender.sendMessage("§e/restartcountdown unfreeze §7- 全移動制限を解除");
        sender.sendMessage("§e/restartcountdown reload §7- 設定と定期予約を再読み込み");
        sender.sendMessage("§7TPモードの時間は入場禁止ではなく、TP先から動けない時間です。");
    }

    private String formatCoordinate(double value) {
        if (value == Math.rint(value)) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }

    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] args
    ) {
        if (!sender.isOp()) {
            return List.of();
        }

        List<String> candidates = new ArrayList<>();

        if (args.length == 1) {
            candidates.add("kick");
            candidates.add("tp");
            candidates.add("cancel");
            candidates.add("unlock");
            candidates.add("unfreeze");
            candidates.add("reload");
        } else if (args.length == 2
                && (equalsIgnoreCase(args[0], "kick") || equalsIgnoreCase(args[0], "tp"))) {
            candidates.add("30");
            candidates.add("60");
            candidates.add("300");
        } else if (args.length == 3
                && (equalsIgnoreCase(args[0], "kick") || equalsIgnoreCase(args[0], "tp"))) {
            candidates.add("0");
            candidates.add("5");
            candidates.add("10");
            candidates.add("15");
        } else if (args.length == 4 && equalsIgnoreCase(args[0], "kick")) {
            candidates.add("資源更新のため");
            candidates.add("プラグイン適用のため");
            candidates.add("サーバーメンテナンスのため");
        } else if (args.length == 4 && equalsIgnoreCase(args[0], "tp")) {
            for (World world : Bukkit.getWorlds()) {
                candidates.add(world.getName());
            }
        } else if (args.length >= 5 && args.length <= 7 && equalsIgnoreCase(args[0], "tp")) {
            candidates.add("0");
        } else if (args.length == 8 && equalsIgnoreCase(args[0], "tp")) {
            candidates.add("資源更新のため");
            candidates.add("プラグイン適用のため");
            candidates.add("サーバーメンテナンスのため");
        }

        return filterByPrefix(candidates, args[args.length - 1]);
    }

    private boolean equalsIgnoreCase(String value, String expected) {
        return value.equalsIgnoreCase(expected);
    }

    private List<String> filterByPrefix(List<String> values, String prefix) {
        String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
        return values.stream()
                .filter(value -> value.toLowerCase(Locale.ROOT).startsWith(lowerPrefix))
                .toList();
    }
}
