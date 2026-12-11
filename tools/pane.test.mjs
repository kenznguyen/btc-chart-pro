import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const src = fs.readFileSync(new URL('../app/src/main/assets/lwc/pane.js', import.meta.url), 'utf8');
const context = vm.createContext({ window: {} });
vm.runInContext(src, context);
const paneFromHeights = context.window.LwcPane.paneFromHeights;

test('double-tap in the price pane opens the price dialog', () => {
  assert.equal(paneFromHeights(100, [600, 200, 100]), 'price');
});

test('double-tap in the upper half of the indicator pane opens DMI', () => {
  assert.equal(paneFromHeights(650, [600, 200, 100]), 'dmi');
});

test('double-tap in the lower half of the indicator pane opens MFIB', () => {
  assert.equal(paneFromHeights(750, [600, 200, 100]), 'mfib');
});

test('double-tap in the volume pane does not open MFIB', () => {
  assert.equal(paneFromHeights(850, [600, 200, 100]), 'price');
});
