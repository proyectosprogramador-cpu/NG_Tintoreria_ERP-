package com.ngtintoreria.erp.receiving;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.*;
public interface FabricReceptionRepository extends JpaRepository<FabricReception,UUID>{
    List<FabricReception> findBySalesOrderId(UUID salesOrderId);
    @Query("select r.salesOrderId from FabricReception r where r.id=:id")
    Optional<UUID> findSalesOrderIdById(@Param("id") UUID id);
    @Query(value="select nextval('reception_number_seq')",nativeQuery=true) Long nextNumber();
}
