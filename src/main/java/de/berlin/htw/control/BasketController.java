package de.berlin.htw.control;

import java.security.Principal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response.Status;

import de.berlin.htw.boundary.dto.Basket;
import de.berlin.htw.boundary.dto.Item;
import de.berlin.htw.boundary.dto.Order;
import de.berlin.htw.entity.dto.OrderEntity;
import de.berlin.htw.entity.dto.OrderItemEntity;
import de.berlin.htw.entity.dto.UserEntity;
import io.quarkus.redis.datasource.RedisDataSource;
import io.quarkus.redis.datasource.hash.HashCommands;
import io.quarkus.redis.datasource.keys.KeyCommands;

/**
 * @author Alexander Stanik [alexander.stanik@htw-berlin.de]
 */
@Dependent
public class BasketController {

    private static final int MAX_ITEMS = 10;
    private static final Duration BASKET_TTL = Duration.ofMinutes(2);

    @Inject
    protected RedisDataSource redisDS;

    @PersistenceContext
    EntityManager entityManager;

    protected HashCommands<String, String, Item> itemCommands;
    protected KeyCommands<String> keyCommands;

    @PostConstruct
    protected void init() {
        itemCommands = redisDS.hash(Item.class);
        keyCommands = redisDS.key();
    }

    public Basket getBasket(final Principal principal) {
        return toBasket(currentUser(principal), findItems(principal));
    }

    public void clearBasket(final Principal principal) {
        keyCommands.del(basketKey(principal));
    }

    public Basket addItem(final Principal principal, final String productId, final Item item) {
        final String key = basketKey(principal);
        if (itemCommands.hexists(key, productId)) {
            throw new WebApplicationException("Product already exists in basket", Status.CONFLICT);
        }

        final Item itemToStore = copyItem(item);
        itemToStore.setProductId(productId);

        final List<Item> items = findItems(principal);
        items.add(itemToStore);
        validateBasket(items, currentUser(principal));

        itemCommands.hset(key, productId, itemToStore);
        keyCommands.expire(key, BASKET_TTL);
        return toBasket(currentUser(principal), items);
    }

    public Basket removeItem(final Principal principal, final String productId) {
        final String key = basketKey(principal);
        if (!itemCommands.hexists(key, productId)) {
            throw new NotFoundException("Product not found in basket");
        }
        itemCommands.hdel(key, productId);
        final List<Item> items = findItems(principal);
        if (items.isEmpty()) {
            keyCommands.del(key);
        } else {
            keyCommands.expire(key, BASKET_TTL);
        }
        return toBasket(currentUser(principal), items);
    }

    public Basket changeCount(final Principal principal, final String productId, final Item item) {
        if (item.getCount() == null || item.getCount() < 1) {
            throw new BadRequestException("Item count must be at least 1");
        }

        final String key = basketKey(principal);
        final Item existingItem = itemCommands.hget(key, productId);
        if (existingItem == null) {
            throw new NotFoundException("Product not found in basket");
        }

        existingItem.setCount(item.getCount());
        final List<Item> items = findItems(principal);
        items.removeIf(existing -> productId.equals(existing.getProductId()));
        items.add(existingItem);
        validateBasket(items, currentUser(principal));

        itemCommands.hset(key, productId, existingItem);
        keyCommands.expire(key, BASKET_TTL);
        return toBasket(currentUser(principal), items);
    }

    //Aufgabe 2 - nicht mehr als 10 items
    private void validateBasket(final List<Item> items, final UserEntity user) {
        if (items.stream().mapToInt(Item::getCount).sum() > MAX_ITEMS) {
            throw new BadRequestException("Basket must not contain more than 10 items");
        }
        validateCovered(items, user);
    }

    //Aufgab5
    @Transactional
    public Order checkout(final Principal principal) {
        final UserEntity user = entityManager.find(UserEntity.class, currentUser(principal).getId(), LockModeType.PESSIMISTIC_WRITE);
        final List<Item> items = findItems(principal);
        if (items.isEmpty()) {
            throw new NotFoundException("Basket is empty");
        }

        validateCovered(items, user);

        final OrderEntity orderEntity = new OrderEntity();
        orderEntity.setUser(user);
        orderEntity.setTotal(total(items));

        for (Item item : items) {
            final OrderItemEntity orderItem = new OrderItemEntity();
            orderItem.setOrder(orderEntity);
            orderItem.setProductId(item.getProductId());
            orderItem.setProductName(item.getProductName());
            orderItem.setCount(item.getCount());
            orderItem.setPrice(item.getPrice());
            orderEntity.getItems().add(orderItem);
        }

        user.setBalance(user.getBalance() - orderEntity.getTotal());
        entityManager.persist(orderEntity);
        keyCommands.del(basketKey(principal));

        return toOrder(orderEntity);
    }

    private void validateCovered(final List<Item> items, final UserEntity user) {
        if (total(items) > user.getBalance()) {
            throw new WebApplicationException("Insufficient balance", Status.CONFLICT);
        }
    }

    private Basket toBasket(final UserEntity user, final List<Item> items) {
        final Basket basket = new Basket();
        basket.setItems(items);
        basket.setTotal(total(items));
        basket.setRemainingBalance(user.getBalance() - basket.getTotal());
        return basket;
    }

    private Order toOrder(final OrderEntity orderEntity) {
        final Order order = new Order();
        order.setTotal(orderEntity.getTotal());
        order.setItems(orderEntity.getItems().stream()
                .map(this::toItem)
                .sorted(Comparator.comparing(Item::getProductId))
                .toList());
        return order;
    }

    private Item toItem(final OrderItemEntity entity) {
        final Item item = new Item();
        item.setProductId(entity.getProductId());
        item.setProductName(entity.getProductName());
        item.setCount(entity.getCount());
        item.setPrice(entity.getPrice());
        return item;
    }

    private List<Item> findItems(final Principal principal) {
        final Map<String, Item> items = itemCommands.hgetall(basketKey(principal));
        final List<Item> sortedItems = new ArrayList<>(items.values());
        sortedItems.sort(Comparator.comparing(Item::getProductId));
        return sortedItems;
    }

    private float total(final List<Item> items) {
        return items.stream()
                .map(item -> item.getCount() * item.getPrice())
                .reduce(0f, Float::sum);
    }

    private UserEntity currentUser(final Principal principal) {

        return (UserEntity) principal;
    }

    private String basketKey(final Principal principal) {

        return "basket:" + currentUser(principal).getId();
    }

    private Item copyItem(final Item source) {
        final Item copy = new Item();
        copy.setProductName(source.getProductName());
        copy.setProductId(source.getProductId());
        copy.setCount(source.getCount());
        copy.setPrice(source.getPrice());
        return copy;
    }
}
