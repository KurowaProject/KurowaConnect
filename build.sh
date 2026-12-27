#!/bin/bash
# クロワコネクト v1.1 ビルド: Linuxサーバー .deb と Android APK を作る
set -e
cd "$(dirname "$0")"
TC="${KUROWA_TOOLCHAIN:-$HOME/workspace/.android-toolchain}"
export JAVA_HOME="$TC/jdk-17.0.21.1+2"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$TC/sdk/build-tools/android-14"
AJAR="$TC/sdk/platforms/android-34/android.jar"

echo "== deb を作る =="
rm -rf build/deb-root
mkdir -p build/deb-root/DEBIAN \
  build/deb-root/usr/bin \
  build/deb-root/usr/lib/systemd/user \
  build/deb-root/usr/share/applications \
  build/deb-root/usr/share/doc/kurowa-connect-server
install -m 755 server/kurowa-connect-server build/deb-root/usr/bin/kurowa-connect-server
install -m 644 server/kurowa-connect.service build/deb-root/usr/lib/systemd/user/kurowa-connect.service
install -m 644 server/kurowa-connect.desktop build/deb-root/usr/share/applications/kurowa-connect.desktop
install -m 644 README.md build/deb-root/usr/share/doc/kurowa-connect-server/README.md
cat > build/deb-root/DEBIAN/control <<'EOF'
Package: kurowa-connect-server
Version: 1.1.0
Section: net
Priority: optional
Architecture: all
Depends: python3
Maintainer: KurowaProject
Description: クロワコネクト サーバー
 Linux PCとAndroidアプリ「クロワコネクト」をLANでつなぐサーバー。
 ファイル送受信、クリップボード、通知、URLを開く、PC状態表示ができる。
 Python3標準ライブラリのみで動く。
EOF
cat > build/deb-root/DEBIAN/postinst <<'EOF'
#!/bin/sh
set -e
echo ""
echo "クロワコネクト サーバーをインストールしました🥐"
echo "自動起動を有効にして起動するには、ログイン中のユーザーで次を実行してください:"
echo ""
echo "  systemctl --user enable --now kurowa-connect.service"
echo ""
echo "ペアリングコードの表示:"
echo ""
echo "  kurowa-connect-server code"
echo ""
echo "Androidアプリ「クロワコネクト」でPCを探して、コードを入力するとつながります。"
echo ""
exit 0
EOF
chmod 755 build/deb-root/DEBIAN/postinst
find build/deb-root -type d -exec chmod 755 {} +
dpkg-deb --build --root-owner-group build/deb-root kurowa-connect-server_1.1.0_all.deb

echo "== APK を作る =="
rm -rf build/classes build/dex build/res.zip build/unsigned.apk build/app.apk build/aligned.apk
mkdir -p build/classes build/dex
"$BT/aapt2" compile --dir android/res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$AJAR" \
  --manifest android/AndroidManifest.xml build/res.zip
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 -classpath "$AJAR" \
  -d build/classes android/src/jp/kurowa/connect/MainActivity.java
"$BT/d8" --min-api 21 --lib "$AJAR" --output build/dex $(find build/classes -name '*.class')
cp build/unsigned.apk build/app.apk
python3 -c "import zipfile; z=zipfile.ZipFile('build/app.apk','a'); z.write('build/dex/classes.dex','classes.dex'); z.close()"
"$BT/zipalign" -f 4 build/app.apk build/aligned.apk

KS="$TC/kurowa-connect.keystore"
PASS_FILE="$TC/kurowa-connect-keystore.pass"
if [ ! -f "$PASS_FILE" ]; then
  python3 -c "import secrets,string; print(''.join(secrets.choice(string.ascii_letters+string.digits) for _ in range(24)))" > "$PASS_FILE"
  chmod 600 "$PASS_FILE"
fi
KS_PASS="$(cat "$PASS_FILE")"
if [ ! -f "$KS" ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -alias kurowa-connect -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Kurowa Connect, O=KurowaProject, C=JP" >/dev/null 2>&1
  chmod 600 "$KS"
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out kurowa-connect-v1.1.apk build/aligned.apk
"$BT/apksigner" verify kurowa-connect-v1.1.apk
"$BT/aapt2" dump badging kurowa-connect-v1.1.apk | head -6
ls -lh kurowa-connect-server_1.1.0_all.deb kurowa-connect-v1.1.apk
echo "ビルド完了"
