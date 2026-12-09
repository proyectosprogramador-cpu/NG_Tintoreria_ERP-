export type ReceptionBalance = {
  item: any;
  registered: number;
  current: number;
  available: number;
  remaining: number;
};

const number = (value: any) => Number.isFinite(Number(value)) ? Number(value) : 0;
const unitOf = (item: any) => String(item?.unit || '').trim().toUpperCase();
const rounded = (value: number) => Math.round(value * 1e9) / 1e9;
const format = (value: number) => new Intl.NumberFormat('es-PE', {maximumFractionDigits: 3}).format(value);
export const isPhysicalItem = (item: any) => ['KG', 'M', 'ROLLO'].includes(unitOf(item));

// Usa los mismos tres decimales que se guardan para cada medida.
export function receptionMeasure(value: any): number {
  const amount = number(value);
  const [coefficient, exponent = '0'] = Math.abs(amount).toString().toLowerCase().split('e');
  const [whole, fraction = ''] = coefficient.split('.');
  const digits = BigInt(whole + fraction);
  const shift = 3 + Number(exponent) - fraction.length;
  const divisor = shift < 0 ? 10n ** BigInt(-shift) : 1n;
  const scaled = shift < 0 ? (digits + divisor / 2n) / divisor : digits * 10n ** BigInt(shift);
  return Math.sign(amount) * Number(scaled.toString() + 'e-3');
}

export function rollQuantity(roll: any, item: any, persisted = false): number {
  switch (unitOf(item)) {
    case 'KG': return persisted && roll.netKg != null ? number(roll.netKg) : rounded(receptionMeasure(roll.grossKg) - receptionMeasure(roll.tareKg));
    case 'M': return receptionMeasure(roll.meters);
    case 'ROLLO': return 1;
    default: return 0;
  }
}

// Las recepciones pendientes también ocupan saldo; una cancelación lo devuelve.
export function receptionBalances(order: any, receptions: any[], editingId?: string, currentRolls: any[] = []): ReceptionBalance[] {
  const items: any[] = order?.items || [];
  return items.map(item => {
    let registered = 0;
    for (const reception of receptions) {
      if (reception.header.salesOrderId !== order.header.id || reception.header.status === 'CANCELLED' || reception.header.id === editingId) continue;
      for (const roll of reception.rolls || []) {
        if (roll.salesOrderItemId === item.id) registered += rollQuantity(roll, item, true);
      }
    }
    const current = currentRolls.filter(roll => roll.salesOrderItemId === item.id).reduce((total, roll) => total + rollQuantity(roll, item), 0);
    registered = rounded(registered);
    const available = rounded(number(item.quantity) - registered);
    return {item, registered, current: rounded(current), available, remaining: rounded(available - current)};
  });
}

export function nextReceptionItem(order: any, receptions: any[], editingId?: string, currentRolls: any[] = []): string {
  return receptionBalances(order, receptions, editingId, currentRolls).find(balance => isPhysicalItem(balance.item) && balance.remaining > 0)?.item.id || '';
}

export function receptionRollError(order: any, receptions: any[], editingId: string | undefined, currentRolls: any[]): string {
  if (!order) return 'No se pudo verificar el pedido. Actualice la consulta antes de continuar.';
  if (!currentRolls.length) return 'Registre al menos un rollo.';
  if (currentRolls.length > 500) return 'Una recepción no puede contener más de 500 rollos.';
  for (let index = 0; index < currentRolls.length; index++) {
    const roll = currentRolls[index];
    const item = order.items.find((line: any) => line.id === roll.salesOrderItemId);
    if (!item) return 'Seleccione una partida válida para el rollo ' + (index + 1) + '.';
    if (!isPhysicalItem(item)) return 'La partida #' + item.lineNo + ' no admite recepción física de rollos.';
    for (const [field, label] of [['declaredKg', 'Peso declarado'], ['grossKg', 'Peso bruto'], ['tareKg', 'Tara'], ['meters', 'Metros']]) {
      if (!Number.isFinite(Number(roll[field] ?? 0)) || Number(roll[field] ?? 0) < 0) return label + ' debe ser un valor válido y no negativo en el rollo ' + (index + 1) + '.';
    }
    if (receptionMeasure(roll.grossKg) < receptionMeasure(roll.tareKg)) return 'La tara no puede superar el peso bruto del rollo ' + (index + 1) + '.';
    if (rollQuantity(roll, item) <= 0) return 'El rollo ' + (index + 1) + ' requiere ' + (unitOf(item) === 'KG' ? 'un peso neto' : 'un metraje') + ' mayor que cero.';
  }
  const used = new Set(currentRolls.map(roll => roll.salesOrderItemId));
  const excess = receptionBalances(order, receptions, editingId, currentRolls).find(balance => used.has(balance.item.id) && balance.remaining < 0);
  if (excess) return 'La partida #' + excess.item.lineNo + ' supera el saldo disponible: quedan ' + format(Math.max(0, excess.available)) + ' ' + excess.item.unit + ' y esta recepción registra ' + format(excess.current) + ' ' + excess.item.unit + '. Corrija la cantidad o seleccione una partida pendiente.';
  return '';
}
