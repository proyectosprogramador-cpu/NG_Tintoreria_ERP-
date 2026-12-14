import test from 'node:test';
import assert from 'node:assert/strict';
import {parseBankCsv,decimalCents,bankClosingCents} from '../src/bank-csv.ts';

test('extract CSV accepts header, dates, directions and decimal comma in controlled template',()=>{
 const rows=parseBankCsv([
  'fecha;referencia;concepto;tipo;importe',
  '2026-12-13;ABC-01;Depósito de cliente;ABONO;250,50',
  '2026-12-13;ABC-02;Comisión bancaria;CARGO;5.25'
 ].join('\n'));
 assert.equal(rows.length,2);
 assert.equal(rows[0].direction,'IN');
 assert.equal(rows[0].amount,250.5);
 assert.equal(rows[1].direction,'OUT');
 assert.equal(bankClosingCents('100.00',rows),34525);
 assert.equal(decimalCents('-12,34',true),-1234);
});

test('extract CSV rejects duplicate references, invalid dates and malformed values',()=>{
 assert.throws(()=>parseBankCsv('2026-12-13;X;Ingreso;IN;5\n2026-12-13;X;Egreso;OUT;2'),/repetida/);
 assert.throws(()=>parseBankCsv('2026-02-30;X;Ingreso;IN;5'),/fecha inválida/);
 assert.throws(()=>parseBankCsv('2026-12-13;X;Ingreso;IN;5.234'),/máximo dos decimales/);
 assert.throws(()=>parseBankCsv('2026-12-13;X;Ingreso;IN;0'),/positivo/);
 assert.throws(()=>parseBankCsv('2026-12-13;X;Ingreso;OTRO;5'),/tipo no válido/);
 assert.throws(()=>parseBankCsv('2026-12-13;X;Ingreso;IN'),/5 columnas/);
});

test('negative bank balances allowed in statement, but amounts cannot be negative',()=>{
 assert.equal(decimalCents('-100.00',true),-10000);
 assert.throws(()=>decimalCents('-2.00'),/Importe inválido/);
 assert.equal(parseBankCsv('2026-12-13;REF-1;"Abono; cliente";IN;5.00')[0].description,'Abono; cliente');
});
