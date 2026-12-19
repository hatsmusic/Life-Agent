#!/usr/bin/env node
// CSS token ratchet: count design-token debt in a stylesheet and fail
// when it grows past a baseline. Debt may only decrease.
//
// Usage:
//   node check.mjs <file.css> [--baseline baseline.json]
//
// Baseline JSON shape (all optional):
//   { "hex": 170, "lt12": 43, "radius": 21, "hoverUnguarded": 104,
//     "varMin": 129 }
//
// Without a baseline it prints the counts and exits 0, so you can
// record today's numbers as tomorrow's ceiling.
import { readFileSync } from 'node:fs';

const args = process.argv.slice(2);
const file = args.find((a) => !a.startsWith('--'));
if (!file) {
  console.error('usage: node check.mjs <file.css> [--baseline baseline.json]');
  process.exit(2);
}
let baseline = {};
const bi = args.indexOf('--baseline');
if (bi >= 0 && args[bi + 1]) baseline = JSON.parse(readFileSync(args[bi + 1], 'utf8'));

const css = readFileSync(file, 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
const count = (re) => (css.match(re) || []).length;
const distinct = (re) => new Set(css.match(re) || []).size;

const tokens = {
  // hard-coded hex colours instead of design tokens
  hex: count(/#[0-9a-fA-F]{3,8}\b/g),
  // font sizes below 12px
  lt12: count(/font-size\s*:\s*(?:[0-9]|1[01])(?:\.\d+)?px/g),
  // distinct border-radius values (tiers should stay few)
  radius: distinct(/border-radius\s*:\s*[^;]+/g),
  // :hover rules -- review that they are guarded for touch devices
  hover: count(/:hover/g),
  // design-token usages; more is better
  varUses: count(/var\(--/g),
};

const fails = [];
const cap = (key, label) => {
  if (baseline[key] != null && tokens[key] > baseline[key]) {
    fails.push(`${label} ${tokens[key]} > baseline ${baseline[key]}`);
  }
};
cap('hex', 'hex colours');
cap('lt12', 'font-size <12px');
cap('radius', 'radius tiers');
cap('hover', ':hover rules');
if (baseline.varMin != null && tokens.varUses < baseline.varMin) {
  fails.push(`var(-- uses ${tokens.varUses} < baseline ${baseline.varMin}`);
}

console.log(JSON.stringify({ file, tokens, gate: fails.length ? 'FAIL' : 'PASS', fails }, null, 2));
process.exit(fails.length ? 3 : 0);
