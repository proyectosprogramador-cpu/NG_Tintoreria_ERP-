import assert from 'node:assert/strict';
import test from 'node:test';
import {roadmapGroups,roadmapModuleCount,roadmapStatus,filterRoadmap} from '../src/module-roadmap.ts';

test('the roadmap distinguishes code in review from planned and fiscal-only features', () => {
  const all = roadmapGroups.flatMap(group=>group.modules);
  assert.equal(new Set(all.map(module=>module.id)).size,all.length);
  assert.equal(all.length,roadmapModuleCount);
  assert.ok(all.length>=15);
  assert.equal(all.find(module=>module.id==='accounting')?.status,'review');
  assert.equal(all.find(module=>module.id==='transfers')?.status,'review');
  assert.equal(all.find(module=>module.id==='cash-counts')?.status,'review');
  assert.equal(all.find(module=>module.id==='employees')?.status,'review');
  assert.equal(all.find(module=>module.id==='attendance')?.status,'review');
  assert.equal(all.find(module=>module.id==='contracts-shifts')?.status,'review');
  assert.equal(all.find(module=>module.id==='payroll')?.status,'planned');
  assert.equal(all.find(module=>module.id==='transport-guides')?.status,'fiscal');
  for (const module of all) {
    assert.ok(module.title.length>4);
    assert.ok(module.summary.length>30);
    assert.ok(module.plannedFeatures.length>=3);
    assert.ok(roadmapStatus[module.status].label.length>8);
  }
});

test('roadmap search finds blocked modules without changing live navigation', () => {
  const invoices = filterRoadmap(roadmapGroups,'  FACTURAS ELECTRONICAS ');
  assert.deepEqual(invoices.flatMap(group=>group.modules.map(module=>module.id)),['invoices']);
  const cash = filterRoadmap(roadmapGroups,' ARQUEOS ');
  assert.deepEqual(cash.flatMap(group=>group.modules.map(module=>module.id)),['cash-counts']);
  const unknown = filterRoadmap(roadmapGroups,'no-existe-xyz');
  assert.deepEqual(unknown,[]);
  const all = filterRoadmap(roadmapGroups,' ');
  assert.equal(all.length,roadmapGroups.length);
  assert.notEqual(all,roadmapGroups);
});

test('a roadmap module is descriptive only and has no active route, API endpoint, or mutable state', () => {
  for (const module of roadmapGroups.flatMap(group=>group.modules)) {
    assert.equal('route' in module,false);
    assert.equal('api' in module,false);
    assert.equal('enabled' in module,false);
  }
});
