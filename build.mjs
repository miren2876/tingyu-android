import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { copyFileSync, cpSync, existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = dirname(fileURLToPath(import.meta.url));
const shared = join(root, '..', 'android-apk');
const sdk = resolve(process.argv[2] || process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT || join(shared, 'sdk'));
const jdk = resolve(process.argv[3] || process.env.JAVA_HOME || join(shared, 'gradle-home/jdks/eclipse_adoptium-21-amd64-windows.2'));
const exe = process.platform === 'win32' ? '.exe' : '';
const tools = join(sdk, 'build-tools/37.0.0');
const platform = join(sdk, 'platforms/android-37.0/android.jar');
const jtool = name => join(jdk, 'bin', name + exe);
const atool = name => join(tools, name + exe);
const signer = join(tools, 'lib/apksigner.jar');
const d8 = join(tools, 'lib/d8.jar');
for (const file of [platform, signer, d8, ...['java','javac','keytool','jar'].map(jtool), ...['aapt2','zipalign'].map(atool)]) {
  if (!existsSync(file) || !statSync(file).isFile()) throw Error(`Missing existing tool: ${file}. Run node build.mjs <sdk-dir> <jdk-dir>; no downloads are performed.`);
}
const run = (bin, ...args) => {
  console.log(`> ${basename(bin)} ${args[0] || ''}`);
  const result = spawnSync(bin, args, { stdio: 'inherit', cwd: root, windowsHide: true });
  if (result.error) throw result.error;
  if (result.status !== 0) throw Error(`${basename(bin)}: ${result.signal || result.status}`);
};
const make = path => (mkdirSync(path, { recursive: true }), path);
const stage = mkdtempSync(join(make(join(root, '.build')), 'apk-'));
const assets = make(join(stage, 'assets'));
const classes = make(join(stage, 'classes'));
const dex = make(join(stage, 'dex'));
const dist = make(join(root, 'dist'));
const keys = make(join(root, '.signing'));
const keystore = join(keys, 'tingyu-debug.p12');
const res = join(stage, 'resources.zip');
const base = join(stage, 'base.apk');
const aligned = join(stage, 'aligned.apk');
const candidate = join(stage, 'signed.apk');
const java = jtool('java'), jar = jtool('jar'), align = atool('zipalign'), aapt = atool('aapt2');
const classJar = join(stage, 'classes.jar');
const audios = join(assets, 'web/demo');
cpSync(join(root, 'web'), join(assets, 'web'), { recursive: true });
run(process.execPath, join(root, 'scripts/demo-audio.mjs'), audios);
run(process.execPath, join(root, 'scripts/verify.cjs'), audios);
run(process.execPath, join(root, 'scripts/source-worker-check.cjs'));
run(process.execPath, join(root, 'scripts/musicfree-subscription-check.cjs'));
run(process.execPath, join(root, 'scripts/qq-mobile-qr-check.cjs'));
run(aapt, 'compile', '--dir', join(root, 'res'), '-o', res);
run(aapt, 'link', '-I', platform, '--manifest', join(root, 'AndroidManifest.xml'), '-o', base, res);
const src = join(root, 'src');
const files = readdirSync(src, { recursive: true }).filter(file => file.endsWith('.java')).map(file => join(src, file));
run(jtool('javac'), '--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-classpath', platform, '-d', classes, ...files);
const tests = make(join(stage, 'test-classes'));
const testCp = [classes, tests, platform].join(process.platform === 'win32' ? ';' : ':');
run(jtool('javac'), '-encoding', 'UTF-8', '-cp', classes, '-d', tests, ...['PlaybackModeCheck','ProxyCheck','CacheFileCheck','StreamQualityCheck','PlaybackOrderCheck','SourceVersionCheck','QishuiAudioCheck'].map(name=>join(root, `scripts/${name}.java`)));
run(java, '-cp', testCp, 'app.tingyu.music.PlaybackModeCheck');
run(java, '-cp', testCp, 'app.tingyu.music.ProxyCheck');
run(java, '-cp', testCp, 'app.tingyu.music.CacheFileCheck', join(audios, 'demo-wave.wav'));
run(java, '-cp', testCp, 'app.tingyu.music.StreamQualityCheck');
run(java, '-cp', testCp, 'app.tingyu.music.PlaybackOrderCheck');
run(java, '-cp', testCp, 'app.tingyu.music.SourceVersionCheck');
run(java, '-cp', testCp, 'app.tingyu.music.QishuiAudioCheck');
run(jar, 'cf', classJar, '-C', classes, '.');
run(java, '-cp', d8, 'com.android.tools.r8.D8', '--release', '--min-api', '28', '--lib', platform, '--output', dex, classJar);
// Windows AAPT2 can emit backslashes with -A; jar writes canonical asset names.
run(jar, 'uf0M', base, '-C', dex, 'classes.dex', '-C', stage, 'assets');
run(align, '-P', '16', '-f', '4', base, aligned);
if (!existsSync(keystore)) {
  // This key is only for local testing. Keep it to install updates over this build.
  run(jtool('keytool'), '-genkeypair', '-noprompt', '-storetype', 'PKCS12', '-keystore', keystore, '-storepass', 'android', '-alias', 'tingyu-debug', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=Tingyu Local Test,O=Tingyu,C=CN');
}
run(java, '-jar', signer, 'sign', '--ks', keystore, '--ks-key-alias', 'tingyu-debug', '--ks-pass', 'pass:android', '--v4-signing-enabled', 'false', '--out', candidate, aligned);
run(align, '-c', '-P', '16', '4', candidate);
run(java, '-jar', signer, 'verify', '--verbose', candidate);
run(aapt, 'dump', 'badging', candidate);
run(java, join(root, 'scripts/ApkCheck.java'), candidate, assets);
const manifest = readFileSync(join(root, 'AndroidManifest.xml'), 'utf8');
const version = manifest.match(/android:versionName="(\d+\.\d+\.\d+)"/)?.[1];
const versionCode = manifest.match(/android:versionCode="([1-9]\d*)"/)?.[1];
if (!version || !versionCode) throw Error('Missing Android version name or code');
const [major, minor, patch] = version.split('.').map(Number);
if (major > 0 || minor > 2 || minor === 2 && patch > 5) throw Error('Android versionName is capped at 0.2.5');
const apk = join(dist, `Tingyu-${version}-${versionCode}.apk`);
copyFileSync(candidate, apk);
console.log(`APK: ${apk}\nSHA256: ${createHash('sha256').update(readFileSync(apk)).digest('hex')}\nStage: ${stage}`);
