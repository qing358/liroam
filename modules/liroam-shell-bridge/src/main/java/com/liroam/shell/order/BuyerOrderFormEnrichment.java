package com.liroam.shell.order;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.liroam.catalog.SkuBinding;
import com.liroam.catalog.SkuBindings;
import com.liroam.pricing.catalog.ShellSkuDirectory;

import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.order.order.entity.dos.OrderItem;
import cn.lili.modules.order.order.entity.vo.OrderDetailVO;
import cn.lili.modules.order.order.entity.vo.OrderItemVO;
import cn.lili.modules.order.order.entity.vo.OrderSimpleVO;

/**
 * 买家订单列表 / 详情响应只增 {@code form} / {@code goodsType}，供买家站按卡形态分叉「查看卡 / 查看物流」。
 */
@ControllerAdvice
public class BuyerOrderFormEnrichment implements ResponseBodyAdvice<Object> {

    private final SkuBindings bindings;
    private final ShellSkuDirectory skus;

    public BuyerOrderFormEnrichment(SkuBindings bindings, ShellSkuDirectory skus) {
        this.bindings = bindings;
        this.skus = skus;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType, ServerHttpRequest request, ServerHttpResponse response) {
        if (!(body instanceof ResultMessage<?> message) || message.getResult() == null) {
            return body;
        }
        Object result = message.getResult();
        if (result instanceof IPage<?> page) {
            for (Object row : page.getRecords()) {
                if (row instanceof OrderSimpleVO order) {
                    enrich(order);
                }
            }
        }
        else if (result instanceof OrderDetailVO detail) {
            enrich(detail);
        }
        return body;
    }

    void enrich(OrderSimpleVO order) {
        List<String> skuIds = new ArrayList<>();
        List<OrderItemVO> items = order.getOrderItems();
        if (items != null) {
            for (OrderItemVO item : items) {
                if (item.getSkuId() != null) {
                    skuIds.add(item.getSkuId());
                }
            }
        }
        apply(order, skuIds);
    }

    void enrich(OrderDetailVO detail) {
        List<String> skuIds = new ArrayList<>();
        List<OrderItem> items = detail.getOrderItems();
        if (items != null) {
            for (OrderItem item : items) {
                if (item.getSkuId() != null) {
                    skuIds.add(item.getSkuId());
                }
            }
        }
        Resolved resolved = resolve(skuIds);
        detail.setForm(resolved.form());
        detail.setGoodsType(resolved.goodsType());
    }

    private void apply(OrderSimpleVO order, Collection<String> skuIds) {
        Resolved resolved = resolve(skuIds);
        order.setForm(resolved.form());
        order.setGoodsType(resolved.goodsType());
    }

    private Resolved resolve(Collection<String> skuIds) {
        Set<String> ids = new LinkedHashSet<>();
        for (String id : skuIds) {
            if (id != null && !id.isBlank()) {
                ids.add(id.trim());
            }
        }
        Map<String, SkuBinding> bound = bindings.findByShellSkuIds(ids);
        List<String> goodsTypes = new ArrayList<>();
        for (String id : ids) {
            skus.find(id).map(ShellSkuDirectory.ShellSku::goodsType).filter(Objects::nonNull).ifPresent(goodsTypes::add);
        }
        String goodsType = aggregateGoodsType(goodsTypes);
        String form = OrderCardForm.resolve(ids, bound, goodsTypes);
        return new Resolved(form, goodsType);
    }

    private static String aggregateGoodsType(List<String> goodsTypes) {
        if (goodsTypes.isEmpty()) {
            return null;
        }
        if (goodsTypes.stream().anyMatch(ShellSkuDirectory.PHYSICAL_GOODS::equals)) {
            return ShellSkuDirectory.PHYSICAL_GOODS;
        }
        return goodsTypes.get(0);
    }

    private record Resolved(String form, String goodsType) {
    }
}
