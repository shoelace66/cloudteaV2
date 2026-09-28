package com.cloudtea.catalog;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Comparator;

@RestController
@RequestMapping("/api/v1/public")
public class PublicCatalogController {
    private final JdbcClient jdbc;
    private final CatalogService catalog;
    private final com.cloudtea.identity.PublicTenantScope scope;

    public PublicCatalogController(JdbcClient jdbc, CatalogService catalog,com.cloudtea.identity.PublicTenantScope scope) {
        this.jdbc = jdbc; this.catalog = catalog; this.scope=scope;
    }

    @GetMapping("/stores")
    List<Map<String, Object>> stores(@RequestParam(required=false)@DecimalMin("-90")@DecimalMax("90")Double latitude,
                                     @RequestParam(required=false)@DecimalMin("-180")@DecimalMax("180")Double longitude) {
        if((latitude==null)!=(longitude==null))throw new ApiException(HttpStatus.BAD_REQUEST,"INCOMPLETE_LOCATION","latitude 和 longitude 必须同时提供；也可以不授权位置并手动选店");
        var stores=jdbc.sql("SELECT id::text, tenant_id::text, name, address, phone, business_hours, latitude, longitude FROM store WHERE status='ACTIVE' AND tenant_id=:t::uuid AND EXISTS(SELECT 1 FROM tenant WHERE id=:t::uuid AND status='ACTIVE') ORDER BY name").param("t",scope.tenant()).query().listOfRows();
        if(latitude!=null){for(var store:stores){if(store.get("latitude") instanceof Number lat&&store.get("longitude") instanceof Number lng)store.put("distanceMeters",Math.round(distance(latitude,longitude,lat.doubleValue(),lng.doubleValue())));else store.put("distanceMeters",null);}stores.sort(Comparator.comparingLong(s->s.get("distanceMeters") instanceof Number n?n.longValue():Long.MAX_VALUE));}
        return stores;
    }

    @GetMapping("/products")
    List<ProductView> products(@RequestParam String tenantId, @RequestParam String storeId,
                               @RequestParam(required = false) @Min(0) @Max(10_000_000) Long budgetMaxFen,
                               @RequestParam(defaultValue = "") List<String> avoidTags) {
        return catalog.search(scope.validate(tenantId), storeId, budgetMaxFen, avoidTags);
    }

    @GetMapping("/products/{skuId}")
    org.springframework.http.ResponseEntity<ProductView> product(@org.springframework.web.bind.annotation.PathVariable java.util.UUID skuId,
            @RequestParam String tenantId, @RequestParam String storeId) {
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(catalog.detail(scope.validate(tenantId),storeId,skuId));
    }

    private double distance(double lat1,double lon1,double lat2,double lon2){double r=6371000,phi1=Math.toRadians(lat1),phi2=Math.toRadians(lat2),dPhi=Math.toRadians(lat2-lat1),dLambda=Math.toRadians(lon2-lon1);double a=Math.sin(dPhi/2)*Math.sin(dPhi/2)+Math.cos(phi1)*Math.cos(phi2)*Math.sin(dLambda/2)*Math.sin(dLambda/2);return r*2*Math.atan2(Math.sqrt(a),Math.sqrt(1-a));}
}
