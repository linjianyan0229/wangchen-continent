package com.wangchen.market;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import com.wangchen.market.MarketService.Category;
import com.wangchen.market.MarketService.Listing;
import com.wangchen.market.MarketService.Sort;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/market")
public class MarketController {
    private final MarketService market;

    public MarketController(MarketService market) { this.market = market; }

    @GetMapping("/listings")
    public ApiResponse<MarketService.Page> browse(@RequestParam(defaultValue = "ALL") Category category,
                                                  @RequestParam(defaultValue = "") String keyword,
                                                  @RequestParam(defaultValue = "LATEST") Sort sort,
                                                  @RequestParam(defaultValue = "1") int page) {
        return ApiResponse.ok(market.browse(category, keyword, sort, page));
    }

    @GetMapping("/my-listings")
    public ApiResponse<List<Listing>> mine() { return ApiResponse.ok(market.myListings()); }

    @GetMapping("/history")
    public ApiResponse<List<Listing>> history() { return ApiResponse.ok(market.history()); }

    @GetMapping("/prices")
    public ApiResponse<List<MarketService.MarketPrice>> prices() { return ApiResponse.ok(market.prices()); }

    public record ListRequest(@io.swagger.v3.oas.annotations.media.Schema(implementation = Long.class) JsonNode itemId,
                              @io.swagger.v3.oas.annotations.media.Schema(implementation = Integer.class) JsonNode quantity,
                              @io.swagger.v3.oas.annotations.media.Schema(implementation = Long.class) JsonNode priceStones) {}

    @PostMapping("/listings")
    public ApiResponse<Listing> list(@RequestBody ListRequest request) {
        long itemId = integer(request.itemId());
        long quantity = integer(request.quantity());
        if (quantity > Integer.MAX_VALUE) throw new BusinessException(400, "物品数量过大");
        return ApiResponse.ok(market.list(itemId, (int) quantity, integer(request.priceStones())));
    }

    private static long integer(JsonNode value) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0)
            throw new BusinessException(400, "物品编号、寄售数量和售价必须为正整数");
        return value.longValue();
    }

    @PostMapping("/listings/{id}/buy")
    public ApiResponse<Listing> buy(@PathVariable long id) { return ApiResponse.ok(market.buy(id)); }

    @PostMapping("/listings/{id}/cancel")
    public ApiResponse<Listing> cancel(@PathVariable long id) { return ApiResponse.ok(market.cancel(id)); }
}
