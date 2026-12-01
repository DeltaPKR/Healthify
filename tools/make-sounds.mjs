// Synthesises every sound effect in the app. No samples, no licences: the
// files in app/src/main/res/raw are exactly what this script produces.
//
//   node tools/make-sounds.mjs            writes res/raw/sfx_*.ogg (needs ffmpeg)
//   node tools/make-sounds.mjs --wav dir  also writes plain WAVs into dir
//
// One palette for all of them, in C major pentatonic so any two sounds that
// overlap agree: kalimba and marimba plucks, glass bells, water drops and
// leaf rustle, under one short room reverb.

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const SR = 44100;
const ROOT = path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const OUT = path.join(ROOT, 'app/src/main/res/raw');

// ── Notes ────────────────────────────────────────────────────────────────
const N = {
  E4: 329.63, G4: 392.0, A4: 440.0, C5: 523.25, D5: 587.33, E5: 659.25, G5: 783.99,
  A5: 880.0, C6: 1046.5, D6: 1174.66, E6: 1318.51, G6: 1567.98,
};

// ── Building blocks ──────────────────────────────────────────────────────
let seed = 7;
const noise = () => { seed = (seed * 1664525 + 1013904223) >>> 0; return (seed / 2 ** 31) - 1; };
const buf = (sec) => new Float64Array(Math.ceil(sec * SR));
const mix = (into, from, atSec = 0, gain = 1) => {
  const o = Math.round(atSec * SR);
  for (let i = 0; i < from.length && i + o < into.length; i++) into[i + o] += from[i] * gain;
  return into;
};

/** A struck bar: partials [ratio, level, decay seconds] plus a tiny mallet click. */
function struck(f, sec, partials, { attack = 0.002, click = 0.04 } = {}) {
  const b = buf(sec);
  for (let i = 0; i < b.length; i++) {
    const t = i / SR;
    let v = 0;
    for (const [r, a, tau] of partials) if (f * r < SR * 0.45) v += a * Math.exp(-t / tau) * Math.sin(2 * Math.PI * f * r * t);
    b[i] = v * (1 - Math.exp(-t / attack)) + click * noise() * Math.exp(-t / 0.0016);
  }
  return release(b);
}

/** Fades a voice's second half out, so a note that still rings never ends in a click. */
function release(b) {
  const from = Math.floor(b.length * 0.5);
  for (let i = from; i < b.length; i++) b[i] *= 0.5 * (1 + Math.cos((Math.PI * (i - from)) / (b.length - from)));
  return b;
}
const kalimba = (f, sec = 0.9) => struck(f, sec, [[1, 1, 0.34], [2, 0.13, 0.18], [3, 0.05, 0.1], [6.27, 0.07, 0.03]], { click: 0.03 });
const marimba = (f, sec = 0.5) => struck(f, sec, [[1, 1, 0.16], [3.98, 0.22, 0.06], [9.8, 0.06, 0.02]], { attack: 0.0015, click: 0.05 });
const bell = (f, sec = 1.6) => struck(f, sec, [[1, 1, 0.62], [2, 0.28, 0.45], [2.76, 0.16, 0.3], [5.4, 0.06, 0.12]], { attack: 0.004, click: 0.0 });

/** A drop into water: a short sine whose pitch bends from [f0] to [f1]. */
function drop(f0, f1, sec, tau, bend = 0.06) {
  const b = buf(sec);
  let phase = 0;
  for (let i = 0; i < b.length; i++) {
    const t = i / SR;
    const k = Math.min(1, t / bend);
    const f = f0 * Math.pow(f1 / f0, k * k * (3 - 2 * k));
    phase += (2 * Math.PI * f) / SR;
    b[i] = (Math.sin(phase) + 0.14 * Math.sin(2 * phase)) * (1 - Math.exp(-t / 0.0018)) * Math.exp(-t / tau);
  }
  return release(b);
}

/** Band-pass filtered noise in random little bursts: leaves moving. */
function rustle(sec, centre, grains, { rise = 0 } = {}) {
  const b = buf(sec);
  const env = buf(sec);
  for (let g = 0; g < grains; g++) {
    const at = ((g + (noise() + 1) * 0.5) / grains) * sec * 0.82;
    const len = 0.02 + (noise() + 1) * 0.022;
    const lvl = 0.45 + (noise() + 1) * 0.28;
    for (let i = Math.floor(at * SR); i < Math.min(env.length, (at + len * 4) * SR); i++) {
      const t = i / SR - at;
      env[i] += lvl * (1 - Math.exp(-t / 0.004)) * Math.exp(-t / len);
    }
  }
  // RBJ band-pass, centre gliding up by [rise] octaves.
  let x1 = 0, x2 = 0, y1 = 0, y2 = 0;
  for (let i = 0; i < b.length; i++) {
    const t = i / SR;
    const f = centre * Math.pow(2, rise * (t / sec));
    const w = (2 * Math.PI * f) / SR, alpha = Math.sin(w) / (2 * 0.9), a0 = 1 + alpha;
    const x = noise();
    const y = (alpha * x - alpha * x2 + 2 * Math.cos(w) * y1 - (1 - alpha) * y2) / a0;
    x2 = x1; x1 = x; y2 = y1; y1 = y;
    b[i] = y * env[i] * Math.sin(Math.PI * Math.min(1, t / sec + 0.06));
  }
  return b;
}

/** One small room for everything (Schroeder: four damped combs, two all-passes). */
function room(dry, wet = 0.12, tail = 0.5) {
  const out = new Float64Array(dry.length + Math.ceil(tail * SR));
  const combs = [1557, 1617, 1491, 1422].map((d) => ({ d, b: new Float64Array(d), i: 0, lp: 0 }));
  const alls = [225, 556].map((d) => ({ d, b: new Float64Array(d), i: 0 }));
  for (let n = 0; n < out.length; n++) {
    const x = n < dry.length ? dry[n] : 0;
    let s = 0;
    for (const c of combs) {
      const y = c.b[c.i];
      c.lp = y * 0.65 + c.lp * 0.35;
      c.b[c.i] = x + c.lp * 0.72;
      c.i = (c.i + 1) % c.d;
      s += y;
    }
    s *= 0.25;
    for (const a of alls) {
      const y = a.b[a.i];
      const v = s + y * 0.5;
      a.b[a.i] = v;
      a.i = (a.i + 1) % a.d;
      s = y - v * 0.5;
    }
    out[n] = x + s * wet;
  }
  return out;
}

/** Trims the silent end, fades it out and sets the peak level. */
function master(b, peakDb) {
  let peak = 0;
  for (const v of b) peak = Math.max(peak, Math.abs(v));
  let end = b.length;
  while (end > 1 && Math.abs(b[end - 1]) < peak * 0.0015) end--;
  const out = b.slice(0, Math.min(b.length, end + Math.round(0.01 * SR)));
  const fade = Math.min(out.length, Math.round(0.02 * SR));
  const g = Math.pow(10, peakDb / 20) / (peak || 1);
  for (let i = 0; i < out.length; i++) {
    const k = i > out.length - fade ? (out.length - i) / fade : 1;
    out[i] *= g * k;
  }
  return out;
}

const run = (voice, notes, gap, sec, gains = []) => {
  const b = buf(sec);
  notes.forEach((f, i) => mix(b, voice(f), i * gap, gains[i] ?? 1));
  return b;
};

// ── The sounds ───────────────────────────────────────────────────────────
// Each returns a mastered mono buffer. Peaks are chosen so the everyday
// ones sit well under the rewards.
const SOUNDS = {
  // A choice in the check-in: barely there.
  tap: () => master(room(struck(N.E5, 0.16, [[1, 1, 0.045], [3.98, 0.18, 0.02]], { attack: 0.001, click: 0.05 }), 0.05, 0.1), -13),
  // Next question. Played at rising pitches, so a check-in climbs the scale.
  step: () => master(room(marimba(N.C5, 0.4), 0.09, 0.25), -10),
  // A glass of water.
  drop: () => {
    const b = buf(0.42);
    mix(b, drop(430, 1080, 0.22, 0.05));
    mix(b, drop(760, 1500, 0.16, 0.03, 0.04), 0.085, 0.32);
    return master(room(b, 0.16, 0.35), -8);
  },
  // A glass taken back.
  undrop: () => master(room(drop(980, 400, 0.24, 0.05, 0.08), 0.12, 0.25), -11),
  // Something logged: a meal, an activity, a note.
  pop: () => {
    const b = buf(0.7);
    mix(b, kalimba(N.C5, 0.6), 0, 0.9);
    mix(b, kalimba(N.G5, 0.6), 0.045, 0.75);
    return master(room(b, 0.1, 0.3), -9);
  },
  // A habit ticked. Pitch climbs with each one done that day.
  tick: () => master(room(kalimba(N.E5, 0.6), 0.1, 0.3), -9),
  // Undo, delete.
  remove: () => master(room(run((f) => marimba(f, 0.3), [N.A4, N.E4], 0.075, 0.45, [0.8, 1]), 0.08, 0.2), -11),
  // A goal reached: water, all habits.
  goal: () => {
    const b = buf(1.5);
    mix(b, kalimba(N.G5), 0, 0.9);
    mix(b, kalimba(N.C6), 0.1, 1);
    mix(b, bell(N.E6, 1.2), 0.2, 0.34);
    return master(room(b, 0.16, 0.6), -7);
  },
  // Check-in complete, as the ring lands.
  complete: () => {
    const b = buf(2.4);
    [N.C5, N.E5, N.G5, N.C6].forEach((f, i) => { mix(b, kalimba(f, 1), i * 0.09, 0.85); mix(b, bell(f, 1.4), i * 0.09, 0.22); });
    mix(b, bell(N.C6, 1.8), 0.36, 0.4);
    mix(b, bell(N.E6, 1.8), 0.4, 0.26);
    return master(room(b, 0.2, 0.8), -5);
  },
  // A streak milestone.
  milestone: () => {
    const b = buf(3.2);
    [N.C5, N.E5, N.G5, N.A5, N.C6, N.E6, N.G6].forEach((f, i) => { mix(b, kalimba(f, 1.1), i * 0.085, 0.8); mix(b, bell(f, 1.4), i * 0.085, 0.2); });
    [N.C5, N.G5, N.C6, N.E6, N.G6].forEach((f, i) => mix(b, bell(f, 2.2), 0.66 + i * 0.02, 0.42 - i * 0.05));
    mix(b, rustle(1.1, 4200, 16), 0.5, 0.16);
    return master(room(b, 0.24, 1.0), -4);
  },
  // The fern grows a frond: leaves, then a small climb.
  grow: () => {
    const b = buf(1.7);
    mix(b, rustle(0.75, 2600, 13, { rise: 0.9 }), 0, 0.5);
    [N.G5, N.A5, N.C6, N.D6, N.E6].forEach((f, i) => mix(b, kalimba(f, 0.8), 0.22 + i * 0.07, 0.34 + i * 0.05));
    mix(b, bell(N.G6, 1), 0.6, 0.12);
    return master(room(b, 0.2, 0.7), -7);
  },
  // Touching the fern.
  rustle: () => master(room(rustle(0.5, 3600, 9, { rise: 0.35 }), 0.08, 0.2), -13),
  // Workout timers: heard over a room, so louder and drier.
  count: () => master(room(struck(N.C6 * 0.95, 0.12, [[1, 1, 0.03], [1.5, 0.4, 0.016]], { attack: 0.001, click: 0.1 }), 0.03, 0.06), -5),
  go: () => {
    const b = buf(0.6);
    mix(b, marimba(N.G5, 0.5), 0, 0.8);
    mix(b, marimba(N.C6, 0.5), 0.02, 1);
    return master(room(b, 0.08, 0.2), -3);
  },
  done: () => {
    const b = buf(0.9);
    [N.C5, N.E5, N.G5].forEach((f, i) => mix(b, kalimba(f, 0.8), i * 0.03, 0.9));
    return master(room(b, 0.12, 0.4), -4);
  },
  rest: () => {
    const b = buf(1.3);
    mix(b, bell(N.E6, 1), 0, 0.9);
    mix(b, bell(N.C6, 1.1), 0.2, 1);
    return master(room(b, 0.12, 0.4), -4);
  },
  // A personal record.
  record: () => {
    const b = buf(1.6);
    [N.G5, N.C6, N.E6, N.G6].forEach((f, i) => { mix(b, kalimba(f, 0.9), i * 0.07, 0.85); mix(b, bell(f, 1.1), i * 0.07, 0.2); });
    return master(room(b, 0.18, 0.6), -5);
  },
};

// ── Output ───────────────────────────────────────────────────────────────
function wav(samples) {
  const data = Buffer.alloc(44 + samples.length * 2);
  data.write('RIFF', 0); data.writeUInt32LE(36 + samples.length * 2, 4); data.write('WAVEfmt ', 8);
  data.writeUInt32LE(16, 16); data.writeUInt16LE(1, 20); data.writeUInt16LE(1, 22);
  data.writeUInt32LE(SR, 24); data.writeUInt32LE(SR * 2, 28); data.writeUInt16LE(2, 32); data.writeUInt16LE(16, 34);
  data.write('data', 36); data.writeUInt32LE(samples.length * 2, 40);
  samples.forEach((v, i) => data.writeInt16LE(Math.round(Math.max(-1, Math.min(1, v)) * 32767), 44 + i * 2));
  return data;
}

const wavArg = process.argv.indexOf('--wav');
const wavDir = wavArg > 0 ? process.argv[wavArg + 1] : fs.mkdtempSync(path.join(os.tmpdir(), 'sfx-'));
fs.mkdirSync(wavDir, { recursive: true });
fs.mkdirSync(OUT, { recursive: true });

let total = 0;
console.log('name        sec    peak    rms     size');
for (const [name, make] of Object.entries(SOUNDS)) {
  seed = 7;   // every sound is reproducible on its own
  const s = make();
  let peak = 0, sum = 0;
  for (const v of s) { peak = Math.max(peak, Math.abs(v)); sum += v * v; }
  const w = path.join(wavDir, `sfx_${name}.wav`);
  const ogg = path.join(OUT, `sfx_${name}.ogg`);
  fs.writeFileSync(w, wav(s));
  execFileSync('ffmpeg', ['-y', '-loglevel', 'error', '-fflags', '+bitexact', '-i', w, '-map_metadata', '-1',
    '-flags:a', '+bitexact', '-c:a', 'libvorbis', '-q:a', '4', '-ac', '1', ogg]);
  const size = fs.statSync(ogg).size;
  total += size;
  const db = (x) => (20 * Math.log10(x || 1e-9)).toFixed(1).padStart(6);
  console.log(`${name.padEnd(10)} ${(s.length / SR).toFixed(2).padStart(5)} ${db(peak)}  ${db(Math.sqrt(sum / s.length))}  ${String(size).padStart(7)}`);
}
console.log(`${Object.keys(SOUNDS).length} sounds, ${(total / 1024).toFixed(0)} KB`);
