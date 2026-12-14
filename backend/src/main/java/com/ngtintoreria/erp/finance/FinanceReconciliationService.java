package com.ngtintoreria.erp.finance;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Conciliación diagnóstica de los auxiliares contra el mayor.
 * No contabiliza, no emite documentos ni modifica saldos.
 */
@Service
public class FinanceReconciliationService {
    private final JdbcTemplate db;
    public FinanceReconciliationService(JdbcTemplate db){this.db=db;}

    private static BigDecimal decimal(Object raw){
        return raw instanceof BigDecimal b?b:new BigDecimal(String.valueOf(raw==null?0:raw));
    }
    private static void result(Map<String,Object> row,String externalColumn,String ledgerColumn) {
        BigDecimal aux=decimal(row.get(externalColumn));
        BigDecimal gl=decimal(row.get(ledgerColumn));
        BigDecimal delta=aux.subtract(gl);
        row.put("difference",delta);
        row.put("balanced",delta.compareTo(BigDecimal.ZERO)==0);
    }

    public Map<String,Object> report(){
        List<Map<String,Object>> wallets=db.queryForList("""
            select w.id,w.code,w.name,w.wallet_type,w.currency,
                   a.code ledger_account_code,a.name ledger_account_name,
                   coalesce((
                     select sum(case when m.direction='IN' then m.amount else -m.amount end)
                     from fin_money_movements m where m.wallet_id=w.id
                   ),0) movement_balance,
                   coalesce((
                     select sum(l.debit-l.credit) from fin_entry_lines l
                     where l.account_id=w.gl_account_id
                   ),0) ledger_balance
            from fin_wallets w
            join fin_accounts a on a.id=w.gl_account_id
            order by w.wallet_type,w.code
            """);
        for(Map<String,Object> row:wallets)result(row,"movement_balance","ledger_balance");

        List<Map<String,Object>> obligations=db.queryForList("""
            with aux as (
              select o.side,o.control_account_id,
                     count(*) document_count,
                     sum(o.total) document_total,
                     sum(o.applied) applied_total,
                     sum(o.total-o.applied) outstanding
              from fin_obligations o
              group by o.side,o.control_account_id
            )
            select aux.side,aux.control_account_id,a.code ledger_account_code,
                   a.name ledger_account_name,aux.document_count,
                   aux.document_total,aux.applied_total,aux.outstanding,
                   coalesce((
                       select sum(
                         case when aux.side='AR' then l.debit-l.credit
                              else l.credit-l.debit end
                       ) from fin_entry_lines l
                       where l.account_id=aux.control_account_id
                   ),0) ledger_balance
            from aux join fin_accounts a on a.id=aux.control_account_id
            order by aux.side,a.code
            """);
        for(Map<String,Object> row:obligations)result(row,"outstanding","ledger_balance");

        long walletMismatches=wallets.stream().filter(row->!Boolean.TRUE.equals(row.get("balanced"))).count();
        long obligationMismatches=obligations.stream().filter(row->!Boolean.TRUE.equals(row.get("balanced"))).count();
        Map<String,Object> report=new LinkedHashMap<>();
        report.put("generatedAt",OffsetDateTime.now(ZoneId.of("America/Lima")).toString());
        report.put("currency","PEN");
        report.put("wallets",wallets);
        report.put("obligations",obligations);
        report.put("walletMismatches",walletMismatches);
        report.put("obligationMismatches",obligationMismatches);
        report.put("notes",List.of(
          "Este es un diagnóstico de saldos acumulados, no una conciliación bancaria con extractos ni un cierre oficial.",
          "Los documentos CxC/CxP no crean todavía asiento de devengo automático: las diferencias pueden indicar devengos o saldos iniciales pendientes de contabilizar.",
          "Los movimientos de caja/banco y los asientos deben compartir su origen; una diferencia requiere investigar el documento, no ajustarse automáticamente."
        ));
        return report;
    }
}
