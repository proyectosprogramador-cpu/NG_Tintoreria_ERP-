/** Formato controlado para conciliación: fecha;referencia;concepto;tipo;importe.
 *  No interpreta automáticamente el CSV nativo de ningún banco.
 */
export type CsvBankRow={
  transactionDate:string;
  externalReference:string;
  description:string;
  direction:'IN'|'OUT';
  amount:number;
};
function fields(line:string):string[]{
  const out:string[]=[];let current='';let quoted=false;
  for(let i=0;i<line.length;i++){
    const char=line[i];
    if(char==='"'){
      if(quoted&&line[i+1]==='"'){current+='"';i++}
      else quoted=!quoted;
    }else if(char===';'&&!quoted){out.push(current.trim());current=''}
    else current+=char;
  }
  if(quoted)throw new Error('Hay comillas sin cerrar');
  out.push(current.trim());
  return out;
}
export function decimalCents(raw:string,allowNegative=false):number{
  const value=raw.trim().replace(',','.');
  if(!new RegExp(allowNegative?'^-?\\d{1,16}(?:\\.\\d{1,2})?$':'^\\d{1,16}(?:\\.\\d{1,2})?$').test(value))
    throw new Error('Importe inválido. Utilice números sin separadores de miles y máximo dos decimales.');
  const [a,b='']=value.split('.');
  const sign=a.startsWith('-')?-1:1;
  const cents=sign*(Number(a.replace('-',''))*100+Number(b.padEnd(2,'0')));
  if(!Number.isSafeInteger(cents))throw new Error('Importe demasiado grande');
  return cents;
}
export function parseBankCsv(content:string):CsvBankRow[]{
  const lines=content.replace(/^\uFEFF/,'').split(/\r?\n/).filter(v=>v.trim());
  if(!lines.length)throw new Error('El CSV está vacío');
  const first=fields(lines[0]);
  const start=first[0].toLocaleLowerCase('es').includes('fecha')?1:0;
  if(lines.length-start<1||lines.length-start>500)
    throw new Error('El CSV debe tener entre 1 y 500 movimientos');
  const seen=new Set<string>();
  return lines.slice(start).map((raw,i)=>{
    const row=fields(raw);
    if(row.length!==5)throw new Error('Línea '+(start+i+1)+': se esperan 5 columnas separadas por punto y coma');
    const [date,ref,description,type,rawAmount]=row;
    const parsed=new Date(date+'T00:00:00Z');
    if(!/^\d{4}-\d{2}-\d{2}$/.test(date)||!Number.isFinite(parsed.getTime())||
       parsed.toISOString().slice(0,10)!==date)
      throw new Error('Línea '+(start+i+1)+': fecha inválida (AAAA-MM-DD)');
    if(ref.length<1||ref.length>100||seen.has(ref.toUpperCase()))
      throw new Error('Línea '+(start+i+1)+': referencia vacía, repetida o demasiado larga');
    seen.add(ref.toUpperCase());
    if(description.length<1||description.length>300)
      throw new Error('Línea '+(start+i+1)+': concepto obligatorio (máximo 300 caracteres)');
    const direction=({IN:'IN',INGRESO:'IN',ABONO:'IN',OUT:'OUT',EGRESO:'OUT',CARGO:'OUT'} as Record<string,'IN'|'OUT'>)[type.toUpperCase()];
    if(!direction)throw new Error('Línea '+(start+i+1)+': tipo no válido; use IN u OUT');
    const cents=decimalCents(rawAmount);
    if(cents<=0)throw new Error('Línea '+(start+i+1)+': importe debe ser positivo');
    return {transactionDate:date,externalReference:ref,description,direction,amount:cents/100};
  });
}
export function bankClosingCents(opening:string,rows:readonly CsvBankRow[]):number{
  return rows.reduce((sum,row)=>sum+(row.direction==='IN'?1:-1)*Math.round(row.amount*100),
    decimalCents(opening,true));
}
