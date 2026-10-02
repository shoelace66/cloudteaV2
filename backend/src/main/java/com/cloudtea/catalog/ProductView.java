package com.cloudtea.catalog;

import java.time.Instant;
import java.util.List;

public record ProductView(String productId, String skuId, String name, String teaType,
                          List<String> flavorTags, String originClaim, long priceFen,
                          String currency, int available, Instant asOf, String productType) {
    public ProductView(String productId,String skuId,String name,String teaType,List<String> flavorTags,String originClaim,long priceFen,String currency,int available,Instant asOf){
        this(productId,skuId,name,teaType,flavorTags,originClaim,priceFen,currency,available,asOf,"TEA");
    }
}
