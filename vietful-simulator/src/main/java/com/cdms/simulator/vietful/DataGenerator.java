package com.cdms.simulator.vietful;

import net.datafaker.Faker;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Fake inventory data
 */
@Component
public class DataGenerator {
    private final Faker faker = new Faker();

    public static String skuFor(Long productId) {
        return String.format("SKU-%06d", productId);
    }


    public synchronized VietfulProduct newProduct(Long id) {
        return VietfulProduct.builder()
                .productId(id)
                .sku(skuFor(id))
                .partnerSku(partnerSku())
                .productName(faker.commerce().productName())
                .assetType(faker.options().option("Single", "Bundle", "Kit", "Service"))
                .hasSerial(faker.bool().bool())
                .hasExpiration(faker.bool().bool())
                .description(faker.lorem().sentence())
                .color(faker.color().name())
                .size(faker.options().option("S", "M", "L", "XL", "XXL"))
                .isActive(faker.bool().bool())
                .units(List.of(faker.options().option("Piece", "Box", "Kg", "Pack")).toArray(new String[0]))
                .build();
    }


    /**
     * A genuinely different version of the product: one to three attributes change.
     */
    public synchronized VietfulProduct mutate(VietfulProduct p) {
        VietfulProduct next = p;
        int rounds = 1 + faker.number().numberBetween(0, 3);
        for (int i = 0; i < rounds || next.sameBusinessData(p); i++) {
            int k = faker.number().numberBetween(0, 20);
            if (k == 0) {
                next = next.withSku(String.format("SKU-%06d-R%d", p.productId(), faker.number().numberBetween(1, 1_000_000)));
                continue;
            }
            next = switch (k % 10) {
                case 0 -> next.withProductName(faker.commerce().productName());
                case 1 -> next.withActive(!next.isActive());
                case 2 -> next.withAssetType(faker.options().option("Single", "Bundle", "Kit", "Service"));
                case 3 -> next.withColor(faker.color().name());
                case 4 -> next.withSize(faker.options().option("S", "M", "L", "XL", "XXL"));
                case 5 -> next.withDescription(faker.lorem().sentence());
                case 7 -> next.withHasSerial(!next.hasSerial());
                case 8 -> next.withHasExpiration(!next.hasExpiration());
                default -> next.withUnits(new String[]{faker.options().option("Piece", "Box", "Kg", "Pack")});
            };
        }
        return next;
    }

    private String partnerSku() {
        return "PRT-" + faker.number().numberBetween(10_000_000, 99_999_999);
    }


}
