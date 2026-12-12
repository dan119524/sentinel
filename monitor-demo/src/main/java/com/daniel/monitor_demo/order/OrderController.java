package com.daniel.monitor_demo.order;

import com.daniel.monitor_demo.slow.QueryDelay;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/orders")
public class OrderController {
    private final OrderRepository orderRepository;
    private final ObjectProvider<QueryDelay> queryDelay;

    public OrderController(OrderRepository orderRepository, ObjectProvider<QueryDelay> queryDelay) {
        this.orderRepository = orderRepository;
        this.queryDelay = queryDelay;
    }

    @GetMapping
    public List<Order> getAllOrders() {
        return orderRepository.findAll();
    }

    @PostMapping
    @Transactional
    public Order createOrder(@RequestBody Order order) {
        queryDelay.ifAvailable(QueryDelay::slowDown);
        return orderRepository.save(order);
    }
}
