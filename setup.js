// Run once, after "npx cap add android": node setup.js
// It adds the music plugin, the permissions and the Dhun icon to the generated Android project.
const fs = require('fs');
const path = require('path');

const A = path.join(__dirname, 'android');
if (!fs.existsSync(A)) {
  console.error('Android folder nahi mila. Pehle yeh chalao: npx cap add android');
  process.exit(1);
}
const pkgDir = path.join(A, 'app', 'src', 'main', 'java', 'com', 'dhun', 'player');
if (!fs.existsSync(pkgDir)) {
  console.error('Folder nahi mila: ' + pkgDir);
  console.error('capacitor.config.json me appId "com.dhun.player" hona chahiye. Phir android folder delete karke "npx cap add android" dobara chalao.');
  process.exit(1);
}

// 1. plugin + MainActivity
fs.copyFileSync(path.join(__dirname, 'android-plugin', 'MusicLibraryPlugin.java'), path.join(pkgDir, 'MusicLibraryPlugin.java'));
fs.copyFileSync(path.join(__dirname, 'android-plugin', 'PlayService.java'), path.join(pkgDir, 'PlayService.java'));
fs.writeFileSync(path.join(pkgDir, 'MainActivity.java'), `package com.dhun.player;

import android.os.Bundle;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(MusicLibraryPlugin.class);
        super.onCreate(savedInstanceState);
        hideSystemBars();
    }

    // keep the page (and its music) running when the screen turns off or another app opens
    @Override
    public void onPause() {
        super.onPause();
        if (getBridge() != null && getBridge().getWebView() != null) getBridge().getWebView().resumeTimers();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    // full screen: status bar and navigation bar hide, a swipe from the edge shows them for a moment
    private void hideSystemBars() {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.hide(WindowInsetsCompat.Type.systemBars());
    }
}
`);

// 2. permissions
const mf = path.join(A, 'app', 'src', 'main', 'AndroidManifest.xml');
let m = fs.readFileSync(mf, 'utf8');
if (!m.includes('READ_MEDIA_AUDIO')) {
  m = m.replace('</manifest>',
    '    <uses-permission android:name="android.permission.READ_MEDIA_AUDIO" />\n' +
    '    <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="32" />\n' +
    '</manifest>');
  fs.writeFileSync(mf, m);
}

// 3. app icon (the plain png icons are used instead of the default Capacitor logo)
const res = path.join(A, 'app', 'src', 'main', 'res');
try { fs.rmSync(path.join(res, 'mipmap-anydpi-v26'), { recursive: true, force: true }); } catch (e) {}
const iconsRoot = path.join(__dirname, 'icons-android');
for (const d of fs.readdirSync(iconsRoot)) {
  const from = path.join(iconsRoot, d);
  const to = path.join(res, d);
  fs.mkdirSync(to, { recursive: true });
  for (const f of fs.readdirSync(from)) fs.copyFileSync(path.join(from, f), path.join(to, f));
}

// notification card: icon buttons drawn by us, so they show the same on every phone
(function () {
  const paths = {
    dn_prev: 'M6,6h2v12H6zM9.5,12l8.5,6V6z',
    dn_play: 'M8,5v14l11,-7z',
    dn_pause: 'M6,19h4V5H6v14zM14,5v14h4V5h-4z',
    dn_next: 'M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z'
  };
  const dd = path.join(res, 'drawable');
  fs.mkdirSync(dd, { recursive: true });
  for (const k of Object.keys(paths)) {
    fs.writeFileSync(path.join(dd, k + '.xml'),
      '<?xml version="1.0" encoding="utf-8"?>\n' +
      '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="28dp" android:height="28dp" android:viewportWidth="24" android:viewportHeight="24">\n' +
      '  <path android:fillColor="#E8B04A" android:pathData="' + paths[k] + '" />\n</vector>\n');
  }
  const ld = path.join(res, 'layout');
  fs.mkdirSync(ld, { recursive: true });
  const btn = (id, src) => '  <ImageButton android:id="@+id/' + id + '" android:layout_width="44dp" android:layout_height="44dp" android:background="@android:color/transparent" android:src="@drawable/' + src + '" android:contentDescription="@null" />\n';
  fs.writeFileSync(path.join(ld, 'dhun_notif.xml'),
    '<?xml version="1.0" encoding="utf-8"?>\n' +
    '<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="wrap_content" android:minHeight="56dp" android:orientation="horizontal" android:gravity="center_vertical">\n' +
    '  <LinearLayout android:layout_width="0dp" android:layout_height="wrap_content" android:layout_weight="1" android:orientation="vertical">\n' +
    '    <TextView android:id="@+id/dn_title" android:layout_width="match_parent" android:layout_height="wrap_content" android:singleLine="true" android:ellipsize="end" android:textAppearance="@android:style/TextAppearance.Material.Notification.Title" />\n' +
    '    <TextView android:id="@+id/dn_sub" android:layout_width="match_parent" android:layout_height="wrap_content" android:singleLine="true" android:ellipsize="end" android:textAppearance="@android:style/TextAppearance.Material.Notification.Line2" />\n' +
    '  </LinearLayout>\n' +
    btn('dn_prev', 'dn_prev') + btn('dn_play', 'dn_pause') + btn('dn_next', 'dn_next') +
    '</LinearLayout>\n');
})();

// vibration for button taps
let m2 = fs.readFileSync(mf, 'utf8');
if (!m2.includes('android.permission.VIBRATE')) {
  m2 = m2.replace('</manifest>', '    <uses-permission android:name="android.permission.VIBRATE" />\n</manifest>');
  fs.writeFileSync(mf, m2);
}

// background play: foreground service + notification permission
let m3 = fs.readFileSync(mf, 'utf8');
if (!m3.includes('FOREGROUND_SERVICE_MEDIA_PLAYBACK')) {
  m3 = m3.replace('</manifest>',
    '    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />\n' +
    '    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />\n' +
    '    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />\n' +
    '</manifest>');
}
if (!m3.includes('.PlayService')) {
  m3 = m3.replace('</application>', '        <service android:name=".PlayService" android:exported="false" android:foregroundServiceType="mediaPlayback" />\n    </application>');
}
fs.writeFileSync(mf, m3);

// fixed signing key: every build is signed with debug.keystore, so new APKs install over the old app
try {
  const ks = path.join(__dirname, 'debug.keystore');
  const gf = ['build.gradle', 'build.gradle.kts'].map(n => path.join(A, 'app', n)).find(f => fs.existsSync(f));
  if (gf && fs.existsSync(ks) && gf.endsWith('.gradle')) {
    let g = fs.readFileSync(gf, 'utf8');
    if (!g.includes('dhunSigning')) {
      const kp = ks.replace(/\\/g, '/');
      g = g.replace(/android\s*\{/, "android {\n    // dhunSigning\n    signingConfigs {\n        debug {\n            storeFile file('" + kp + "')\n            storePassword 'android'\n            keyAlias 'androiddebugkey'\n            keyPassword 'android'\n        }\n    }");
      fs.writeFileSync(gf, g);
      console.log('Fixed signing key laga di.');
    }
  }
} catch (e) { console.log('Signing key nahi lagi: ' + e.message); }

console.log('Setup ho gaya. Ab chalao: npx cap sync android');
