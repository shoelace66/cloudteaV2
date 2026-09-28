package com.cloudtea.commerce;

import com.cloudtea.commerce.OrderCommandService.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
    private final OrderCommandService orders;
    public OrderController(OrderCommandService orders){this.orders=orders;}
    @PostMapping("/quote")
    Map<String,Object> quote(@Valid @RequestBody QuoteRequest request){return orders.quote(request);}
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> create(@RequestHeader("Idempotency-Key") @NotBlank @Size(max=80)String key,@Valid @RequestBody CreateOrder request){return orders.create(key,request);}
    @GetMapping
    List<Map<String,Object>> mine(){return orders.mine();}
    @PostMapping("/{id}/cancel")
    Map<String,Object> cancel(@PathVariable UUID id){return orders.cancel(id);}
    @GetMapping("/merchant")
    List<Map<String,Object>> merchant(){return orders.merchant();}
    @PostMapping("/{id}/confirm-external-payment")
    Map<String,Object> confirm(@PathVariable UUID id,@Valid @RequestBody ExternalPayment request){return orders.confirm(id,request);}
    @PostMapping("/{id}/fulfill")
    Map<String,Object> fulfill(@PathVariable UUID id){return orders.fulfill(id);}
}
