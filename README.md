# RestartCountdown 1.2.0

Spigot 1.21.1 / Paper 1.21.1向けのBossBarカウントダウン管理プラグインです。

## 動作環境

- Java 21
- Spigot 1.21.1 または Paper 1.21.1

## 主な機能

- BossBarへ理由と残り時間を毎秒表示
- KICKモードでは、終了時に非OPをkickし、指定分だけ再入場を禁止
- TPモードでは、終了時に非OPを指定座標へ移動し、指定分だけその座標から移動禁止
- TP後の移動制限中も視点変更は可能
- 移動制限中の歩行、ジャンプ、ノックバック、ポータル、別座標へのTPを制限
- 移動制限中に再接続した場合は固定座標へ戻す
- 入場禁止と移動禁止の状態をconfig.ymlへ保存
- 毎日、日本時間2:45から15分間の定期カウントダウンを自動開始
- OPはkick、TP、入場禁止、移動禁止の対象外
- カウントダウン中の途中参加者にもBossBarを表示

## コマンド

### KICK方式

```text
/restartcountdown kick <秒数> <入場禁止分> <理由...>
```

例：60秒後に非OPをkickし、その後5分間ログイン不可にする場合

```text
/restartcountdown kick 60 5 資源更新のため
```

### TP方式

```text
/restartcountdown tp <秒数> <移動禁止分> <ワールド> <x> <y> <z> <理由...>
```

例：30秒後に非OPをworldの0,100,0へ移動し、5分間その場に固定する場合

```text
/restartcountdown tp 30 5 world 0 100 0 プラグイン適用のため
```

TP方式の第2引数は入場禁止時間ではありません。TP先から動けない時間です。
0を指定するとTPだけを行い、移動制限は設定しません。

### 管理コマンド

```text
/restartcountdown cancel
```

実行中のカウントダウンを中止します。

```text
/restartcountdown unlock
```

KICK方式の入場禁止を解除します。

```text
/restartcountdown unfreeze
```

全プレイヤーのTP後移動制限を解除します。

```text
/restartcountdown reload
```

config.ymlと毎日の定期実行予約を再読み込みします。

## 毎日の定期カウントダウン

初期設定では、毎日JST 2:45に900秒のカウントダウンを開始し、3:00にOP以外をkickします。

```yaml
scheduled-countdown:
  enabled: true
  timezone: "Asia/Tokyo"
  hour: 2
  minute: 45
  countdown-seconds: 900
  reason: "定期再起動のため"
  action: "KICK"
  post-action-minutes: 0
```

TP方式にする場合は`action`を`TELEPORT`へ変更し、移動先と移動禁止時間を設定します。

```yaml
scheduled-countdown:
  action: "TELEPORT"
  post-action-minutes: 5
  teleport:
    world: "world"
    x: 0.0
    y: 100.0
    z: 0.0
```

設定変更後はサーバー再起動、または次を実行してください。

```text
/restartcountdown reload
```

サーバーやプラグインが2:45～3:00の途中で起動した場合は、3:00までの残り時間から定期カウントダウンを再開します。

## 注意

このプラグインはカウントダウン終了時のkickまたはTPを行いますが、サーバープロセス自体の停止・起動コマンドは実行しません。実際の自動再起動は、サーバー管理パネルや再起動スクリプト側で3:00 JSTに設定してください。

## Mavenでビルド

```bash
mvn clean package
```

生成物：

```text
target/RestartCountdown-1.2.0.jar
```
