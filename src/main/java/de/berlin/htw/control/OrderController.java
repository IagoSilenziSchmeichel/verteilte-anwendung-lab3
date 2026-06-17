package de.berlin.htw.control;

import java.security.Principal;
import java.util.Comparator;
import java.util.List;

import jakarta.enterprise.context.Dependent;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import de.berlin.htw.boundary.dto.Item;
import de.berlin.htw.boundary.dto.Order;
import de.berlin.htw.boundary.dto.Orders;
import de.berlin.htw.entity.dto.OrderEntity;
import de.berlin.htw.entity.dto.OrderItemEntity;
import de.berlin.htw.entity.dto.UserEntity;

/**
 * @author Alexander Stanik [alexander.stanik@htw-berlin.de]
 */
@Dependent
public class OrderController {

    @PersistenceContext
    EntityManager entityManager;

    public Orders getCompletedOrders(final Principal principal) {
        final UserEntity user = (UserEntity) principal;
        final List<OrderEntity> completedOrders = entityManager
                .createQuery("SELECT DISTINCT o FROM OrderEntity o LEFT JOIN FETCH o.items WHERE o.user.id = :userId ORDER BY o.id", OrderEntity.class)
                .setParameter("userId", user.getId())
                .getResultList();

        final Orders orders = new Orders();
        orders.setBalance(entityManager.find(UserEntity.class, user.getId()).getBalance());
        orders.setOrders(completedOrders.stream()
                .map(this::toOrder)
                .toList());
        return orders;
    }

    private Order toOrder(final OrderEntity entity) {
        final Order order = new Order();
        order.setTotal(entity.getTotal());
        order.setItems(entity.getItems().stream()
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

}
