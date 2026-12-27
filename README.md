# クロワコネクト v1.1 🥐

Linux PCとAndroidをつなぐ、クロワProjectのアプリ。
ファイルの送受信、クリップボードのやり取り、PCへの通知、PCでURLを開く、PCの状態表示ができる。

- Linux用サーバー: `kurowa-connect-server_1.1.0_all.deb`
- Androidアプリ: `kurowa-connect-v1.1.apk`

## インストール

### Linux PC側

```sh
sudo apt install ./kurowa-connect-server_1.1.0_all.deb
systemctl --user enable --now kurowa-connect.service
```

サーバーはログイン中のユーザーで動く（rootでは常駐しない）。
止めたいときは `systemctl --user stop kurowa-connect.service`、
自動起動をやめたいときは `systemctl --user disable kurowa-connect.service`。

手動で起動するだけなら `kurowa-connect-server` でもよい。

### Android側

`kurowa-connect-v1.1.apk` をスマホ／タブレットに送って開き、インストールする。
（提供元不明のアプリの許可を求められたら許可する）

## ペアリング

1. PCとAndroidを同じWi-Fi（同じLAN）につなぐ
2. PCでペアリングコードを表示する

   ```sh
   kurowa-connect-server code
   ```

3. Androidアプリで「LAN内のPCを探す」を押してPCを選ぶ
   （見つからないときはPCのIPアドレスを手入力。TailscaleのIPでもよい）
4. 6桁コードを入力して「ペアリングして接続」

コードは10分で期限切れになる。期限切れや使用後は新しいコードになるので、
つながらないときはPCでもう一度 `kurowa-connect-server code` を実行する。
一度ペアリングすれば、次回からは自動でつながる。

## できること

- **PCの状態表示**: ホスト名、OS、CPU使用率、メモリ、ディスク空き、稼働時間、バッテリー
- **ファイル送信（Android→PC）**: PCの `~/クロワコネクト受信/` に保存される
- **ファイル受信（PC→Android）**: PCの `~/クロワコネクト共有/` に入れたファイルが一覧に出て、
  タップするとAndroidのダウンロードフォルダに保存される
- **クリップボード**: スマホ⇔PCでテキストを送り合える
  （PC側は wl-copy / xclip / xsel のどれかがあると本物のクリップボードに入る。
  無い場合はファイル保存のみで、その旨が表示される）
- **PCへ通知**: notify-send があるPCではデスクトップ通知が表示される
- **PCでURLを開く**: http / https のURLをPCのブラウザで開く
- **メディア操作 / 音量**: 再生・一時停止・次・前（playerctl）と音量スライダー
  （wpctl または pactl。無いPCではその旨が表示される）
- **電源**: PCのロックとサスペンド（実行前に確認ダイアログ。シャットダウン/再起動は無し）
- **アプリ起動**: PCのアプリ一覧を検索してタップで起動
- **コマンド実行**: PCのシェルでコマンドを実行して出力を表示（15秒タイムアウト、履歴付き）
- **共有インテント**: 他のAndroidアプリの「共有」からクロワコネクトを選ぶと、
  ファイルやテキストをPCへ送れる
- **状態グラフ**: ホームでCPU/メモリの推移を折れ線グラフ表示（接続中は数秒ごとに更新）
- **保存済みPC一覧**: ペアリング済みPCを複数保存して切り替えられる
- **Screen Control（画面タブ）**: PC画面のライブ表示とマウス/キーボード操作（下記）

## Screen Control（画面タブ）

「画面」タブでPCの画面を見ながら操作できる。

- 画面表示: xdg-desktop-portal の Screenshot（GNOME Wayland）経由で取得し、
  数秒に数回ポーリングして表示する（タブ表示中のみ。一時停止ボタンあり）。
  gnome-screenshot / grim / spectacle / scrot がある環境ではそちらも試す。
  撮れない環境では理由が表示される
- タッチ操作: タップ＝その位置を左クリック、長押し＝右クリック、
  ドラッグ＝ドラッグ移動、二本指上下スワイプ＝スクロール。
  操作は /dev/uinput の仮想マウス/キーボードで行うので、
  ユーザーに /dev/uinput の書き込み権限が必要
  （無い場合は udev ルールや ACL で許可する）
- キー入力: Enter / BS / Tab / Esc / 矢印 / Ctrl+C / Ctrl+V / Alt+Tab / Super と、
  ASCII文字のテキスト送信ができる
- **制限**: 日本語などの非ASCII文字は直接打てない。
  日本語を送りたいときはクリップボードタブでPCへ送って貼り付ける方法を使ってね
- 画面の更新は数fps程度なので、動画やゲームの操作には向かない

## セキュリティについて

- 同じLAN内での使用を想定している。インターネットにポート（8941）を公開しないこと
- ペアリングしていない端末には、PCの状態もファイルも何も返さない（401）
- PC探索の応答はホスト名とポートだけ
- トークンはPCの `~/.config/kurowa-connect/` に権限600で保存される
- ペアリングを全部やり直したいときは、PCでサーバーを止めて
  `~/.config/kurowa-connect/tokens.json` を消してから起動し直す
- 通信は平文HTTPなので、信頼できないネットワークでは使わないこと
  （外出先からはTailscale経由がおすすめ）

## 仕様メモ

- サーバー: Python3標準ライブラリのみ。HTTP 8941/TCP、探索 8941/UDP
- Android: jp.kurowa.connect、minSdk 21、targetSdk 34
