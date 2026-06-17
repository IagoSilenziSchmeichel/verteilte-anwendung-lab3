package de.berlin.htw;

import java.util.Map;

import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;

import jakarta.inject.Inject;

@QuarkusTest
class BasketValidationTest {

    @Inject
    protected RedisDataSource redisDS;

    @BeforeEach
    void clearRedis() {
        redisDS.flushall();
    }

    @Test
    void testRejectsProductNameLongerThan255Characters() {
        given()
                .contentType(ContentType.JSON)
                .body(validItem("1-2-3-4-5-6", "a".repeat(256), 1, 10f))
                .when()
                .header("X-User-Id", "3")
                .post("/basket/1-2-3-4-5-6")
                .then()
                .statusCode(400);
    }

    @Test
    void testRejectsInvalidProductId() {
        given()
                .contentType(ContentType.JSON)
                .body(validItem("invalid", 1, 10f))
                .when()
                .header("X-User-Id", "3")
                .post("/basket/invalid")
                .then()
                .statusCode(400);
    }

    @Test
    void testRejectsPriceBelowTenEuro() {
        given()
                .contentType(ContentType.JSON)
                .body(validItem("1-2-3-4-5-6", 1, 9.99f))
                .when()
                .header("X-User-Id", "3")
                .post("/basket/1-2-3-4-5-6")
                .then()
                .statusCode(400);
    }

    @Test
    void testRejectsPriceAboveOneHundredEuro() {
        given()
                .contentType(ContentType.JSON)
                .body(validItem("1-2-3-4-5-6", 1, 100.01f))
                .when()
                .header("X-User-Id", "3")
                .post("/basket/1-2-3-4-5-6")
                .then()
                .statusCode(400);
    }

    @Test
    void testRejectsBasketWithMoreThanTenItems() {
        String userId = "3";

        for (int i = 0; i < 10; i++) {
            String productId = i + "-" + i + "-" + i + "-" + i + "-" + i + "-" + i;

            given()
                    .contentType(ContentType.JSON)
                    .body(validItem(productId, 1, 10f))
                    .when()
                    .header("X-User-Id", userId)
                    .post("/basket/" + productId)
                    .then()
                    .statusCode(201);
        }

        given()
                .contentType(ContentType.JSON)
                .body(Map.of("count", 2))
                .when()
                .header("X-User-Id", userId)
                .patch("/basket/9-9-9-9-9-9")
                .then()
                .statusCode(400);
    }

    private Map<String, Object> validItem(String productId, int count, float price) {
        return validItem(productId, "Testprodukt", count, price);
    }

    private Map<String, Object> validItem(String productId, String productName, int count, float price) {
        return Map.of(
                "productId", productId,
                "productName", productName,
                "count", count,
                "price", price
        );
    }
}
