package com.ngtintoreria.erp.sales;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.*;
public interface SalesOrderRepository extends JpaRepository<SalesOrder,UUID>{
    Optional<SalesOrder> findByQuotationId(UUID quotationId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SalesOrder o where o.id=:id")
    Optional<SalesOrder> findLockedById(@Param("id") UUID id);
    @Query(value="select nextval('sales_order_number_seq')",nativeQuery=true) Long nextNumber();
}
