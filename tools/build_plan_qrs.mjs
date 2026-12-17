import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
import { correction, generate } from './lean-qr.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, '..');
const planPath = path.join(rootDir, 'plans', 'opengym-ppl-upgrade-v1.json');
const catalogPath = path.join(rootDir, 'app', 'src', 'main', 'assets', 'opengym_exercises.json');
const outDir = path.join(rootDir, 'plans', 'qr');
fs.mkdirSync(outDir, { recursive: true });

const plan = JSON.parse(fs.readFileSync(planPath, 'utf8'));
const catalog = JSON.parse(fs.readFileSync(catalogPath, 'utf8')).exercises;

const ROUTINE_META = {
  r_push_v2: { tabLabel: '1. Push 推', file: '1_push.png', subtitle: '胸肩三头 · 6动作 18工作组' },
  r_pull_v2: { tabLabel: '2. Pull 拉', file: '2_pull.png', subtitle: '背部二头 · 6动作 19工作组' },
  r_legs_v2: { tabLabel: '3. Legs 腿', file: '3_legs.png', subtitle: '下肢核心 · 6动作 19工作组' },
  r_cond_v2: { tabLabel: '4. 可选第4练', file: '4_optional_day4.png', subtitle: '肩袖核心 + 20m Z2爬坡有氧' }
};

function toBase64Url(buf) {
  return buf.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function fromBase64Url(str) {
  const b64 = str.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((str.length + 3) % 4);
  return Buffer.from(b64, 'base64');
}

function formatPrescription(e) {
  if (e.mode === 'cardio') {
    return `${e.min}分钟 · 速度${e.speed} · 坡度${e.incline}%`;
  }
  const repStr = e.repsMin && e.repsMax ? `${e.repsMin}-${e.repsMax}次` : `${e.reps}次`;
  const wStr = e.weight > 0 ? `${e.weight}kg` : '自重';
  const fail = e.lastToFailure ? ' · 末组力竭' : '';
  return `${e.sets}×${repStr} @ ${wStr}${fail}`;
}

const results = [];

for (const r of plan.routines) {
  const meta = ROUTINE_META[r.id];
  const minEx = r.ex.map((e) => {
    const copy = { ...e };
    delete copy.note;
    if (copy.prog === r.prog) delete copy.prog;
    return copy;
  });

  const bundle = {
    opengym_plan: 1,
    unit: 'kg',
    routines: [
      {
        id: r.id,
        name: r.name,
        prog: r.prog,
        ex: minEx
      }
    ]
  };

  const jsonBytes = Buffer.from(JSON.stringify(bundle), 'utf8');
  const compressed = zlib.deflateRawSync(jsonBytes, { level: 9 });
  const payload = `1.d.${toBase64Url(compressed)}`;
  const url = `https://opengym.ch/r#${payload}`;

  // Round-trip verification matching openGym routine-link.js
  assert.match(payload, /^1\.d\.[A-Za-z0-9_-]+$/);
  assert.ok(url.length <= 2000, `URL too long for ${r.id}: ${url.length}`);
  const inflated = zlib.inflateRawSync(fromBase64Url(payload.slice(4))).toString('utf8');
  const decoded = JSON.parse(inflated);
  assert.equal(decoded.opengym_plan, 1);
  assert.equal(decoded.routines.length, 1);
  assert.equal(decoded.routines[0].ex.length, r.ex.length);

  const qr = generate(url, {
    minCorrectionLevel: correction.L,
    maxCorrectionLevel: correction.L
  });

  const matrixRows = [];
  for (let y = 0; y < qr.size; y++) {
    let rowStr = '';
    for (let x = 0; x < qr.size; x++) {
      rowStr += qr.get(x, y) ? '1' : '0';
    }
    matrixRows.push(rowStr);
  }

  const exercises = r.ex.map((e) => {
    const c = catalog[e.id];
    const displayName = (c && c[1]) ? c[1] : (c && c[0] ? c[0] : e.id);
    return {
      id: e.id,
      name: displayName,
      prescription: formatPrescription(e)
    };
  });

  console.log(`${r.id}: urlLength=${url.length}, qrSize=${qr.size}x${qr.size}`);
  results.push({
    id: r.id,
    tabLabel: meta.tabLabel,
    file: meta.file,
    title: `${r.emoji} ${r.name}`,
    subtitle: meta.subtitle,
    url,
    urlLength: url.length,
    qrSize: qr.size,
    matrixRows,
    exercises
  });
}

fs.writeFileSync(path.join(outDir, 'qr_data.json'), JSON.stringify(results, null, 2), 'utf8');
console.log('Wrote ultra-compact qr_data.json.');
