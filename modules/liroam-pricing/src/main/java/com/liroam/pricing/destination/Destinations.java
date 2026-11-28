package com.liroam.pricing.destination;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.catalog.CardForm;
import com.liroam.catalog.CatalogSettings;
import com.liroam.catalog.SkuBinding.KycGateMode;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.PricingSettings;
import com.liroam.pricing.catalog.ShellSkuShelf;
import com.liroam.pricing.catalog.ShellSkuShelf.ShelfSku;
import com.liroam.pricing.destination.DestinationPlans.Plan;
import com.liroam.pricing.destination.DestinationPlans.RegionPlans;
import com.liroam.pricing.destination.DestinationView.Kind;
import com.liroam.pricing.region.RegionDictionary;
import com.liroam.pricing.region.UsageRegionDescriber;
import com.liroam.pricing.region.UsageRegionView;

/**
 * 买家站目的地聚合（full-dev-plan K3）的唯一出口。目的地只来自使用区域（国家）与区域组；只算买家此刻能买的新卡 SKU：
 * 绑定 LISTED、供应商启用且可上架、含号码 SKU 受全局开关（与 {@code FulfillmentRules} 下单校验同口径），且壳 SKU 在架；
 * 价格只读壳 SKU（{@link ShellSkuShelf}）。供应商与上游资源只用于内部查询，不进任何返回字段。
 */
public class Destinations {

    /** @param form ESIM / PHYSICAL / SOFT；三项为空即不筛 */
    public record PlanFilter(String form, Boolean voice, Boolean kyc) {
    }

    private static final String SELLABLE = """
            SELECT b.id AS binding_id, b.li_goods_sku_id AS sku_id, b.li_goods_id AS goods_id, b.region_id, b.region_group_id, b.form,
                   b.kyc_gate_mode, b.numbered_gate, b.supplier_id, p.card_type_code AS resource_code,
                   t.validity_days AS days, t.data_quota_bytes, t.voice_seconds, t.sms_count
              FROM lr_sku_binding b
              JOIN lr_supplier s ON s.id = b.supplier_id AND s.enabled = 1 AND s.listing_enabled = 1
              JOIN lr_card_product p ON p.id = b.card_product_id
              JOIN lr_plan_template t ON t.id = b.plan_template_id
             WHERE b.sku_kind = 'NEW_CARD' AND b.listing_state = 'LISTED' AND (b.numbered_gate = 0 OR :numbered)
            """;

    private record Binding(long bindingId, String skuId, String goodsId, Long regionId, Long regionGroupId, String form, String kycGateMode,
            boolean numberedGate, long supplierId, String resourceCode, int days, Long dataQuotaBytes, Long voiceSeconds, Integer smsCount) {
    }

    private record Offer(Binding binding, ShelfSku shelf) {
    }

    private record RegionRow(long id, String code, String nameZh, String continent) {
    }

    private record GroupRow(long id, String code, String nameZh, String kind, String nameEn, String aliases, String continent) {
    }

    private record MemberRow(long groupId, long regionId, String code, String nameZh) {
    }

    /** 一个目的地及其在售报价；{@code searchTerms} 已规范化（小写、去空白）。 */
    private record Target(Kind kind, long id, String code, String nameZh, String nameEn, List<String> aliases, String continent,
            List<Long> regionIds, List<String> searchTerms, List<Offer> offers) {

        boolean covers(Binding b) {
            return kind == Kind.COUNTRY ? Objects.equals(b.regionId(), id) : Objects.equals(b.regionGroupId(), id);
        }

        DestinationView view(Map<String, Integer> hotRank) {
            long from = offers.stream().mapToLong(o -> o.shelf().priceFen()).min().orElseThrow();
            return new DestinationView(code, nameZh, nameEn, aliases, kind, continent, from, offers.size(), regionIds.size(), hotRank.containsKey(code));
        }
    }

    private final JdbcClient jdbc;
    private final Settings settings;
    private final RegionDictionary dictionary;
    private final UsageRegionDescriber describer;
    private final ShellSkuShelf shelf;

    public Destinations(JdbcClient jdbc, Settings settings, RegionDictionary dictionary, UsageRegionDescriber describer, ShellSkuShelf shelf) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.dictionary = dictionary;
        this.describer = describer;
        this.shelf = shelf;
    }

    /** 有在售套餐的目的地；{@code q} 按中文名、别名、英文名、拼音全拼与首字母、代码匹配，区域组也按成员匹配。热门在前。 */
    public List<DestinationView> list(String q) {
        String needle = normalize(q);
        Map<String, Integer> hotRank = hotRank();
        return targets().stream()
                .filter(t -> needle.isEmpty() || t.searchTerms().stream().anyMatch(term -> term.contains(needle)))
                .sorted(order(hotRank))
                .map(t -> t.view(hotRank))
                .toList();
    }

    public DestinationPlans plans(String code, PlanFilter filter) {
        String form = filter.form() == null || filter.form().isBlank() ? null : filter.form().strip().toUpperCase(Locale.ROOT);
        if (form != null && Arrays.stream(CardForm.values()).noneMatch(f -> f.name().equals(form))) {
            throw new UserFacingException("套餐形态只能是 ESIM、PHYSICAL 或 SOFT");
        }
        String wanted = code == null ? "" : code.strip();
        List<Target> all = targets();
        Target target = all.stream()
                .filter(t -> t.code().equalsIgnoreCase(wanted))
                .min(Comparator.comparing(Target::kind))
                .orElseThrow(() -> new UserFacingException("这个目的地暂时没有在售套餐"));
        Predicate<Plan> wantedPlan = p -> (form == null || p.form().equals(form))
                && (filter.voice() == null || p.voice() == filter.voice())
                && (filter.kyc() == null || p.kycRequired() == filter.kyc());
        List<RegionPlans> regionPlans = target.kind() != Kind.COUNTRY ? List.of() : all.stream()
                .filter(g -> g.kind() != Kind.COUNTRY && g.regionIds().contains(target.id()))
                .sorted(Comparator.comparing(Target::kind).thenComparingInt(g -> g.regionIds().size()).thenComparing(Target::code))
                .map(g -> new RegionPlans(g.code(), g.nameZh(), g.nameEn(), g.kind(), g.regionIds().size(), plans(g, wantedPlan)))
                .filter(r -> !r.plans().isEmpty())
                .toList();
        return new DestinationPlans(target.view(hotRank()), plans(target, wantedPlan), regionPlans);
    }

    private List<Plan> plans(Target target, Predicate<Plan> wanted) {
        return target.offers().stream()
                .map(o -> plan(o, target))
                .filter(wanted)
                .sorted(Comparator.comparingLong(Plan::priceFen).thenComparingInt(Plan::days).thenComparing(Plan::skuId))
                .toList();
    }

    private List<Target> targets() {
        List<Binding> bindings = jdbc.sql(SELLABLE).param("numbered", settings.get(CatalogSettings.NUMBERED_SKU_ENABLED))
                .query(Binding.class).list();
        if (bindings.isEmpty()) {
            return List.of();
        }
        Map<String, ShelfSku> onShelf = shelf.onShelf(bindings.stream().map(Binding::skuId).toList());
        List<Offer> offers = bindings.stream().filter(b -> onShelf.containsKey(b.skuId())).map(b -> new Offer(b, onShelf.get(b.skuId()))).toList();
        List<Target> targets = new ArrayList<>();
        targets.addAll(countries(ids(offers, Binding::regionId)));
        targets.addAll(groups(ids(offers, Binding::regionGroupId)));
        return targets.stream()
                .map(t -> withOffers(t, offers.stream().filter(o -> t.covers(o.binding())).toList()))
                .toList();
    }

    private static Target withOffers(Target t, List<Offer> offers) {
        return new Target(t.kind(), t.id(), t.code(), t.nameZh(), t.nameEn(), t.aliases(), t.continent(), t.regionIds(), t.searchTerms(), offers);
    }

    private static List<Long> ids(List<Offer> offers, java.util.function.Function<Binding, Long> id) {
        return offers.stream().map(o -> id.apply(o.binding())).filter(Objects::nonNull).distinct().toList();
    }

    private List<Target> countries(Collection<Long> regionIds) {
        if (regionIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT id, code, name_zh, continent FROM lr_usage_region WHERE id IN (:ids)").param("ids", regionIds)
                .query(RegionRow.class).list().stream()
                .map(r -> {
                    Optional<RegionDictionary.RegionProfile> profile = dictionary.profile(r.code());
                    List<String> aliases = profile.map(RegionDictionary.RegionProfile::aliases).orElse(List.of());
                    String nameEn = profile.map(RegionDictionary.RegionProfile::nameEn).orElse(null);
                    return new Target(Kind.COUNTRY, r.id(), r.code(), r.nameZh(), nameEn, aliases, r.continent(), List.of(r.id()),
                            regionTerms(r.code(), r.nameZh()), List.of());
                })
                .toList();
    }

    private List<Target> groups(Collection<Long> groupIds) {
        if (groupIds.isEmpty()) {
            return List.of();
        }
        Map<Long, List<MemberRow>> members = jdbc.sql("""
                SELECT m.group_id, r.id AS region_id, r.code, r.name_zh
                  FROM lr_region_group_member m JOIN lr_usage_region r ON r.id = m.region_id
                 WHERE m.group_id IN (:ids) ORDER BY r.code
                """).param("ids", groupIds).query(MemberRow.class).list().stream()
                .collect(Collectors.groupingBy(MemberRow::groupId, LinkedHashMap::new, Collectors.toList()));
        return jdbc.sql("SELECT id, code, name_zh, kind, name_en, aliases, continent FROM lr_region_group WHERE id IN (:ids)").param("ids", groupIds)
                .query(GroupRow.class).list().stream()
                .map(g -> {
                    List<MemberRow> ms = members.getOrDefault(g.id(), List.of());
                    List<String> aliases = g.aliases() == null ? List.of()
                            : Arrays.stream(g.aliases().split("[,，]")).map(String::strip).filter(a -> !a.isEmpty()).toList();
                    List<String> terms = new ArrayList<>(terms(Stream.concat(Stream.of(g.code(), g.nameZh(), g.nameEn()), aliases.stream())));
                    ms.forEach(m -> terms.addAll(regionTerms(m.code(), m.nameZh())));
                    Kind kind = "GLOBAL".equals(g.kind()) ? Kind.GLOBAL : Kind.REGION_GROUP;
                    return new Target(kind, g.id(), g.code(), g.nameZh(), g.nameEn(), aliases, g.continent(), ms.stream().map(MemberRow::regionId).toList(),
                            List.copyOf(terms), List.of());
                })
                .toList();
    }

    /** 国家 / 地区的搜索词：代码、中文名、字典别名、英文名、拼音全拼与首字母。 */
    private List<String> regionTerms(String code, String nameZh) {
        return dictionary.profile(code)
                .map(p -> {
                    String[] syllables = p.pinyin().split("\\s+");
                    String initials = Arrays.stream(syllables).map(s -> s.substring(0, 1)).collect(Collectors.joining());
                    return terms(Stream.concat(Stream.of(code, nameZh, p.nameEn(), String.join("", syllables), initials), p.aliases().stream()));
                })
                .orElseGet(() -> terms(Stream.of(code, nameZh)));
    }

    private static List<String> terms(Stream<String> raw) {
        return raw.filter(Objects::nonNull).map(Destinations::normalize).filter(s -> !s.isEmpty()).distinct().toList();
    }

    private Plan plan(Offer offer, Target target) {
        Binding b = offer.binding();
        UsageRegionView usage = describer.describe(b.bindingId());
        boolean kyc = !KycGateMode.NONE.name().equals(b.kycGateMode()) || usage.regions().stream().anyMatch(UsageRegionView.Region::kycRequired);
        boolean unlimited = b.dataQuotaBytes() == null;
        return new Plan(b.skuId(), b.goodsId(), offer.shelf().title(), b.days(), b.dataQuotaBytes(), unlimited, b.form(),
                b.voiceSeconds() != null && b.voiceSeconds() > 0, b.smsCount() != null && b.smsCount() > 0, kyc, b.numberedGate(),
                offer.shelf().priceFen(), networks(b, target.regionIds()), usage.headline());
    }

    /** 覆盖地的运营商网络：该供应商生效资费表里、该卡型在这些使用区域的流量行。 */
    private List<String> networks(Binding b, List<Long> regionIds) {
        return jdbc.sql("""
                SELECT DISTINCT l.carrier_raw
                  FROM lr_tariff_line l
                  JOIN lr_tariff_sheet s ON s.id = l.sheet_id AND s.status = 'ACTIVE' AND s.supplier_id = :supplier
                 WHERE l.resource_code = :resource AND l.kind = 'DATA' AND l.region_id IN (:regions)
                """).param("supplier", b.supplierId()).param("resource", b.resourceCode()).param("regions", regionIds)
                .query(String.class).list().stream()
                .filter(Objects::nonNull).map(String::strip).filter(s -> !s.isEmpty() && !s.equals("-"))
                .distinct().sorted().toList();
    }

    private Map<String, Integer> hotRank() {
        Map<String, Integer> rank = new HashMap<>();
        String[] codes = settings.get(PricingSettings.DESTINATION_HOT_CODES).split(",");
        for (String c : codes) {
            if (!c.isBlank()) {
                rank.putIfAbsent(c.strip(), rank.size());
            }
        }
        return rank;
    }

    private static Comparator<Target> order(Map<String, Integer> hotRank) {
        return Comparator.<Target>comparingInt(t -> hotRank.getOrDefault(t.code(), Integer.MAX_VALUE))
                .thenComparing(Target::kind)
                .thenComparing(Comparator.<Target>comparingInt(t -> t.offers().size()).reversed())
                .thenComparing(Target::code);
    }

    private static String normalize(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }
}
