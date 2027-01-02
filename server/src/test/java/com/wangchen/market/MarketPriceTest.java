package com.wangchen.market;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class MarketPriceTest {
    @ParameterizedTest
    @CsvSource({
            "0,0,0", "3,19,0", "4,4,10", "6,39,10", "7,7,20", "9,59,20", "10,10,30",
            "1,20,10", "1,40,20", "1,60,30", "4,60,30", "30,4294967296,30"
    })
    void highestSupplyTierWinsWithoutCompounding(long listings, long quantity, int discount) {
        var quote = MarketService.MarketPrice.quote("test", 100, listings, quantity);
        assertThat(quote.discountPercent()).isEqualTo(discount);
        assertThat(quote.suggestedUnitPrice()).isEqualTo(100 - discount);
        assertThat(quote.activeQuantity()).isEqualTo(quantity);
    }

    @ParameterizedTest
    @CsvSource({"1,1", "15,11", "99999999,69999999"})
    void roundsToWholeStonesAcrossTheAllowedRange(int base, int expected) {
        assertThat(MarketService.MarketPrice.quote("test", base, 10, 10).suggestedUnitPrice()).isEqualTo(expected);
    }
}
