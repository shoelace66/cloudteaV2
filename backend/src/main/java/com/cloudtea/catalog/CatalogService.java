package com.cloudtea.catalog;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@Service
public class CatalogService {
    private final JdbcClient jdbc;

    public CatalogService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public List<ProductView> search(String tenantId, String storeId, Long budgetMaxFen, List<String> avoidTags) {
        return search(tenantId,storeId,budgetMaxFen,avoidTags,List.of(),1);
    }

    public List<ProductView> search(String tenantId, String storeId, Long budgetMaxFen, List<String> avoidTags,
                                    List<String> preferredTeaTypes, int quantity) {
        long budget = budgetMaxFen == null ? 10_000_000L : budgetMaxFen;
        List<String> avoid = avoidTags == null ? List.of() : avoidTags;
        return jdbc.sql("""
                SELECT p.id product_id, s.id sku_id, s.name, p.tea_type, p.flavor_tags,
                       p.origin_claim, s.price_fen, s.currency,
                       (b.on_hand - b.reserved) available, b.updated_at
                FROM product p
                JOIN sku s ON s.tenant_id=p.tenant_id AND s.product_id=p.id
                JOIN stock_balance b ON b.tenant_id=s.tenant_id AND b.sku_id=s.id
                WHERE p.tenant_id=:tenantId::uuid AND b.store_id=:storeId::uuid
                  AND p.status='PUBLISHED' AND s.status='ACTIVE'
                  AND s.price_fen <= :budget AND b.on_hand-b.reserved >= :quantity
                ORDER BY s.price_fen, s.id LIMIT 50
                """)
                .param("tenantId", tenantId).param("storeId", storeId).param("budget", budget).param("quantity",Math.max(1,quantity))
                .query((rs, rowNum) -> new ProductView(
                        rs.getString("product_id"), rs.getString("sku_id"), rs.getString("name"),
                        rs.getString("tea_type"), readArray(rs.getArray("flavor_tags")),
                        rs.getString("origin_claim"), rs.getLong("price_fen"), rs.getString("currency"),
                        rs.getInt("available"), rs.getTimestamp("updated_at").toInstant()))
                .list().stream()
                .filter(item -> Collections.disjoint(item.flavorTags(), avoid))
                .filter(item -> !avoid.contains("strong_bitterness") || item.flavorTags().contains("low_bitterness"))
                .sorted((a,b)->{
                    boolean ap=preferredTeaTypes!=null&&preferredTeaTypes.contains(a.teaType());
                    boolean bp=preferredTeaTypes!=null&&preferredTeaTypes.contains(b.teaType());
                    return ap==bp?Long.compare(a.priceFen(),b.priceFen()):(ap?-1:1);
                })
                .limit(3).toList();
    }

    private List<String> readArray(Array array) {
        if (array == null) return List.of();
        try { return Arrays.asList((String[]) array.getArray()); }
        catch (SQLException ex) { throw new IllegalStateException("无法读取商品标签", ex); }
    }
}
