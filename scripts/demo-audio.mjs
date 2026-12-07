import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

// Original synthesis; no samples, catalog audio, or external rights required.
const destination = process.argv[2];
if (!destination) throw Error('Supply the WAV output directory');
mkdirSync(destination, { recursive: true });
const rate = 24000;
for (const [id, seconds, base, notes] of [
  ['wave', 16, 146.83, [0, 7, 12, 14, 19, 14, 12, 7]],
  ['night', 20, 110.0, [0, 3, 7, 10, 14, 12, 10, 7]],
  ['fog', 16, 130.81, [0, 4, 7, 9, 12, 16, 12, 7]]
]) {
  const n = rate * seconds, wave = Buffer.alloc(44 + n * 2);
  wave.write('RIFF', 0); wave.writeUInt32LE(wave.length - 8, 4); wave.write('WAVEfmt ', 8);
  wave.writeUInt32LE(16, 16); wave.writeUInt16LE(1, 20); wave.writeUInt16LE(1, 22);
  wave.writeUInt32LE(rate, 24); wave.writeUInt32LE(rate * 2, 28); wave.writeUInt16LE(2, 32); wave.writeUInt16LE(16, 34);
  wave.write('data', 36); wave.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) {
    const t = i / rate, pulse = id === 'night' ? 0.53 : 0.68;
    const step = Math.floor(t / pulse), phase = t - step * pulse;
    const freq = base * 2 ** (notes[step % notes.length] / 12);
    const fade = Math.min(1, t / 0.48, (seconds - t) / 1.1);
    const hit = Math.min(1, phase / 0.018) * Math.exp(-4.6 * phase);
    const pad = (Math.sin(t * base * Math.PI) + Math.sin(t * base * Math.PI * 1.002)) * 0.04;
    const pluck = (Math.sin(2 * Math.PI * phase * freq) + 0.23 * Math.sin(4 * Math.PI * phase * freq)) * hit * 0.23;
    wave.writeInt16LE(Math.round((pad + pluck) * fade * 32767), 44 + i * 2);
  }
  writeFileSync(join(destination, `demo-${id}.wav`), wave);
}
