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

    public ProductView detail(String tenantId, String storeId, java.util.UUID skuId) {
        return jdbc.sql("""
                SELECT p.id product_id,s.id sku_id,
                       CASE WHEN strpos(s.name,p.name)>0 THEN s.name ELSE p.name || ' ' || s.name END AS name,
                       p.tea_type,p.product_type,p.flavor_tags,p.origin_claim,
                       s.price_fen,s.currency,b.on_hand-b.reserved available,b.updated_at
                FROM sku s JOIN product p ON p.tenant_id=s.tenant_id AND p.id=s.product_id
                JOIN stock_balance b ON b.tenant_id=s.tenant_id AND b.sku_id=s.id
                JOIN store st ON st.tenant_id=b.tenant_id AND st.id=b.store_id AND st.status='ACTIVE'
                JOIN tenant t ON t.id=st.tenant_id AND t.status='ACTIVE'
                WHERE s.id=:sku AND s.tenant_id=:t::uuid AND b.store_id=:s::uuid
                  AND p.status='PUBLISHED' AND s.status='ACTIVE'
                """).param("sku",skuId).param("t",tenantId).param("s",storeId)
                .query((rs,n)->new ProductView(rs.getString("product_id"),rs.getString("sku_id"),rs.getString("name"),
                        rs.getString("tea_type"),readArray(rs.getArray("flavor_tags")),rs.getString("origin_claim"),
                        rs.getLong("price_fen"),rs.getString("currency"),rs.getInt("available"),rs.getTimestamp("updated_at").toInstant(),rs.getString("product_type")))
                .optional().orElseThrow(()->new com.cloudtea.shared.api.ApiException(org.springframework.http.HttpStatus.NOT_FOUND,
                        "PRODUCT_NOT_FOUND","商品不存在或已下架"));
    }

    public List<ProductView> search(String tenantId, String storeId, Long budgetMaxFen, List<String> avoidTags) {
        return search(tenantId,storeId,budgetMaxFen,avoidTags,List.of(),1,50,null);
    }

    public List<ProductView> search(String tenantId, String storeId, Long budgetMaxFen, List<String> avoidTags,
                                    List<String> preferredTeaTypes, int quantity) {
        return search(tenantId,storeId,budgetMaxFen,avoidTags,preferredTeaTypes,quantity,3,null);
    }
    public List<ProductView> searchGifts(String tenantId,String storeId,Long budgetMaxFen,List<String> avoidTags,int quantity){
        return search(tenantId,storeId,budgetMaxFen,avoidTags,List.of(),quantity,3,"GIFT");
    }
    private List<ProductView> search(String tenantId, String storeId, Long budgetMaxFen, List<String> avoidTags,
                                    List<String> preferredTeaTypes, int quantity,int limit,String productType) {
        long budget = budgetMaxFen == null ? 10_000_000L : budgetMaxFen;
        List<String> avoid = avoidTags == null ? List.of() : avoidTags;
        return jdbc.sql("""
                SELECT p.id product_id, s.id sku_id,
                       CASE WHEN strpos(s.name,p.name)>0 THEN s.name ELSE p.name || ' ' || s.name END AS name,
                       p.tea_type,p.product_type, p.flavor_tags,
                       p.origin_claim, s.price_fen, s.currency,
                       (b.on_hand - b.reserved) available, b.updated_at
                FROM product p
                JOIN sku s ON s.tenant_id=p.tenant_id AND s.product_id=p.id
                JOIN stock_balance b ON b.tenant_id=s.tenant_id AND b.sku_id=s.id
                JOIN store st ON st.tenant_id=b.tenant_id AND st.id=b.store_id AND st.status='ACTIVE'
                WHERE p.tenant_id=:tenantId::uuid AND b.store_id=:storeId::uuid
                  AND p.status='PUBLISHED' AND s.status='ACTIVE' AND (CAST(:productType AS varchar) IS NULL OR p.product_type=:productType)
                  AND s.price_fen <= :budget AND b.on_hand-b.reserved >= :quantity
                ORDER BY s.price_fen, s.id LIMIT 50
                """)
                .param("tenantId", tenantId).param("storeId", storeId).param("budget", budget).param("quantity",Math.max(1,quantity)).param("productType",productType)
                .query((rs, rowNum) -> new ProductView(
                        rs.getString("product_id"), rs.getString("sku_id"), rs.getString("name"),
                        rs.getString("tea_type"), readArray(rs.getArray("flavor_tags")),
                        rs.getString("origin_claim"), rs.getLong("price_fen"), rs.getString("currency"),
                        rs.getInt("available"), rs.getTimestamp("updated_at").toInstant(),rs.getString("product_type")))
                .list().stream()
                .filter(item -> Collections.disjoint(item.flavorTags(), avoid))
                .filter(item -> !avoid.contains("strong_bitterness") || item.flavorTags().contains("low_bitterness"))
                .sorted((a,b)->{
                    boolean ap=preferredTeaTypes!=null&&preferredTeaTypes.contains(a.teaType());
                    boolean bp=preferredTeaTypes!=null&&preferredTeaTypes.contains(b.teaType());
                    return ap==bp?Long.compare(a.priceFen(),b.priceFen()):(ap?-1:1);
                })
                .limit(limit).toList();
    }

    private List<String> readArray(Array array) {
        if (array == null) return List.of();
        try { return Arrays.asList((String[]) array.getArray()); }
        catch (SQLException ex) { throw new IllegalStateException("无法读取商品标签", ex); }
    }
}
