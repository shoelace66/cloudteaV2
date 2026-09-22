package com.cloudtea.catalog;

import java.time.Instant;
import java.util.List;

public record ProductView(String productId, String skuId, String name, String teaType,
                          List<String> flavorTags, String originClaim, long priceFen,
                          String currency, int available, Instant asOf) {}
