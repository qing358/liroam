package cn.lili.modules.payment.kit.params.dto;

import cn.hutool.core.text.CharSequenceUtil;
import cn.lili.common.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.Date;
import java.util.List;

/**
 * 支付参数
 *
 * @author Chopper
 * @since 2021-01-25 19:09
 */
@Data
@ToString
public class CashierParam {

    static final Long MAX_DETAIL_LENGTH = 30L;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CashierMethodOption {
        @Schema(description = "前端支付方式编码(WECHAT/ALIPAY/UNIONPAY/WALLET)")
        private String method;

        @Schema(description = "前端展示名称")
        private String label;

        @Schema(description = "排序权重")
        private int sortOrder;
    }

    @Schema(description = "价格")
    private Double price;

    @Schema(description = "支付title")
    private String title;

    @Schema(description = "支付详细描述")
    private String detail;

    @Schema(description = "订单sn集合")
    private String orderSns;

    @Schema(description = "支持支付方式")
    private List<String> support;

    @Schema(description = "支持支付方式详情（仅含前端方式名与排序，绝不暴露底层收单通道）")
    private List<CashierMethodOption> methods;

    @Schema(description = "订单创建时间")
    private Date createTime;

    @Schema(description = "支付自动结束时间")
    private Long autoCancel;

    @Schema(description = "剩余余额")
    private Double walletValue;

    @Schema(description = "订单促销类型(NORMAL/PINTUAN等)")
    private String orderPromotionType;

    public String getDetail() {
        if (CharSequenceUtil.isEmpty(detail)) {
            return "清单详细";
        }
        return StringUtils.filterSpecialChart(StringUtils.sub(detail, 30));
    }
}
