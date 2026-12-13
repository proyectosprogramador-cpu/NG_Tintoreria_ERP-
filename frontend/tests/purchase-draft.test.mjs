import assert from 'node:assert/strict';
import test from 'node:test';
import {selectCreatedItem} from '../src/purchase-draft.ts';

test('a delayed item response only updates the original purchase line and retains its values', () => {
  const first = {inventoryItemId: 'A', quantity: 10};
  const selected = {inventoryItemId: 'B', quantity: 25, unitPrice: 10, unit: 'KG'};
  const last = {inventoryItemId: 'C', quantity: 15};
  const draft = {supplierId: 'supplier-qa', notes: 'FICTICIO QA', igvRate: 0, lines: [first, selected, last]};
  const result = selectCreatedItem(draft, 1, selected, {id: 'new-item', baseUnit: 'L'}, true);
  assert.deepEqual(result, {...draft, lines: [first, {...selected, inventoryItemId: 'new-item', unit: 'L'}, last]});
  assert.equal(result.lines[0], first);
  assert.equal(result.lines[2], last);
});

test('removing the first of three rows cannot redirect a delayed response to the third row', () => {
  const selected = {inventoryItemId: 'B', quantity: 25};
  const last = {inventoryItemId: 'C', quantity: 15};
  const changed = {lines: [selected, last]};
  assert.equal(selectCreatedItem(changed, 1, selected, {id: 'new-item'}), changed);
  assert.equal(changed.lines[1].inventoryItemId, 'C');
});

test('a late response cannot reopen a closed draft or modify a replaced line', () => {
  const original = {inventoryItemId: 'B', quantity: 25};
  assert.equal(selectCreatedItem(null, 1, original, {id: 'new-item'}), null);
  const replacement = {lines: [{inventoryItemId: 'replacement'}]};
  assert.equal(selectCreatedItem(replacement, 0, original, {id: 'new-item'}), replacement);
  const removed = {lines: []};
  assert.equal(selectCreatedItem(removed, 1, original, {id: 'new-item'}), removed);
});
