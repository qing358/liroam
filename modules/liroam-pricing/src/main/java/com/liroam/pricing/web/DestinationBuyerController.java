package com.liroam.pricing.web;

import java.time.Duration;
import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.common.web.ApiResult;
import com.liroam.pricing.destination.DestinationPlans;
import com.liroam.pricing.destination.DestinationView;
import com.liroam.pricing.destination.Destinations;
import com.liroam.pricing.destination.Destinations.PlanFilter;

/** 买家站目的地聚合（K3）；匿名可读（buyer-api {@code ignored.urls}），短时可缓存。 */
@RestController
public class DestinationBuyerController {

    static final CacheControl CACHE = CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic();

    private final Destinations destinations;

    public DestinationBuyerController(Destinations destinations) {
        this.destinations = destinations;
    }

    @GetMapping("/buyer/liroam/destinations")
    public ResponseEntity<ApiResult<List<DestinationView>>> list(@RequestParam(required = false) String q) {
        return ResponseEntity.ok().cacheControl(CACHE).body(ApiResult.ok(destinations.list(q)));
    }

    @GetMapping("/buyer/liroam/destinations/{code}/plans")
    public ResponseEntity<ApiResult<DestinationPlans>> plans(@PathVariable String code, @RequestParam(required = false) String form,
            @RequestParam(required = false) Boolean voice, @RequestParam(required = false) Boolean kyc) {
        return ResponseEntity.ok().cacheControl(CACHE).body(ApiResult.ok(destinations.plans(code, new PlanFilter(form, voice, kyc))));
    }
}
