package com.liroam.pricing.destination;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.support.TransactionOperations;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.setting.SettingScope;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.PricingSettings;
import com.liroam.pricing.destination.DestinationView.Kind;
import com.liroam.pricing.region.RegionDictionary;

/** 后台旅行卡目的地：区域组成员与展示字段、热门目的地排序（K3 {@code destination.hot_codes}）。 */
public class DestinationAdmin {

    private static final Pattern GROUP_CODE = Pattern.compile("^[A-Z0-9]{1,32}$");
    private static final int ALIASES_MAX = 512;
    private static final Set<String> GROUP_KINDS = Set.of("REGION_GROUP", "GLOBAL");

    public record RegionOption(long id, String code, String nameZh, String nameEn, String continent) {
    }

    public record GroupView(long id, String code, String nameZh, String kind, String nameEn, List<String> aliases, String continent,
            List<String> regionCodes, int listedSkuCount) {
    }

    public record GroupForm(String code, String nameZh, String kind, String nameEn, List<String> aliases, String continent, List<String> regionCodes) {
    }

    public record HotDestination(String code, String nameZh, String kind, boolean onSale) {
    }

    private record GroupRow(long id, String code, String nameZh, String kind, String nameEn, String aliases, String continent) {
    }

    private final JdbcClient jdbc;
    private final TransactionOperations tx;
    private final Settings settings;
    private final AuditLog audit;
    private final RegionDictionary dictionary;
    private final Destinations destinations;

    public DestinationAdmin(JdbcClient jdbc, TransactionOperations tx, Settings settings, AuditLog audit, RegionDictionary dictionary,
            Destinations destinations) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.settings = settings;
        this.audit = audit;
        this.dictionary = dictionary;
        this.destinations = destinations;
    }

    public List<RegionOption> regions() {
        return jdbc.sql("SELECT id, code, name_zh, continent FROM lr_usage_region ORDER BY code").query(RegionRow.class).list().stream()
                .map(r -> new RegionOption(r.id(), r.code(), r.nameZh(), dictionary.profile(r.code()).map(RegionDictionary.RegionProfile::nameEn).orElse(null),
                        r.continent()))
                .toList();
    }

    public List<GroupView> groups() {
        Map<Long, List<String>> members = memberCodesByGroup();
        Map<Long, Integer> listed = listedCounts();
        return jdbc.sql("SELECT id, code, name_zh, kind, name_en, aliases, continent FROM lr_region_group ORDER BY code").query(GroupRow.class).list().stream()
                .map(g -> toView(g, members.getOrDefault(g.id(), List.of()), listed.getOrDefault(g.id(), 0)))
                .toList();
    }

    public GroupView createGroup(GroupForm form, String actor) {
        GroupForm validated = validateForCreate(form);
        return tx.execute(status -> {
            GeneratedKeyHolder keys = new GeneratedKeyHolder();
            jdbc.sql("""
                    INSERT INTO lr_region_group (code, name_zh, kind, name_en, aliases, continent)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """).params(validated.code(), validated.nameZh(), validated.kind(), validated.nameEn(), joinAliases(validated.aliases()),
                    blankToNull(validated.continent())).update(keys);
            long id = Objects.requireNonNull(keys.getKey()).longValue();
            insertMembers(id, validated.regionCodes());
            audit.record(actor, "REGION_GROUP_CREATE", "REGION_GROUP", Long.toString(id), null, groupJson(id));
            return loadView(id);
        });
    }

    public GroupView updateGroup(long id, GroupForm form, String actor) {
        if (form == null) {
            throw new UserFacingException("请填写区域组信息");
        }
        requireGroup(id);
        GroupForm validated = validateForUpdate(form);
        return tx.execute(status -> {
            String beforeJson = groupJson(id);
            jdbc.sql("""
                    UPDATE lr_region_group SET name_zh = ?, kind = ?, name_en = ?, aliases = ?, continent = ?, updated_at = UTC_TIMESTAMP(3)
                     WHERE id = ?
                    """).params(validated.nameZh(), validated.kind(), validated.nameEn(), joinAliases(validated.aliases()), blankToNull(validated.continent()),
                    id).update();
            jdbc.sql("DELETE FROM lr_region_group_member WHERE group_id = ?").param(id).update();
            insertMembers(id, validated.regionCodes());
            audit.record(actor, "REGION_GROUP_UPDATE", "REGION_GROUP", Long.toString(id), beforeJson, groupJson(id));
            return loadView(id);
        });
    }

    public List<HotDestination> hot() {
        Set<String> onSale = onSaleCodes();
        return hotCodesFromSettings().stream().map(code -> resolveHot(code, onSale)).toList();
    }

    public List<HotDestination> setHot(List<String> codes, String actor) {
        List<String> normalized = normalizeHotCodes(codes);
        for (String code : normalized) {
            if (!codeExists(code)) {
                throw new UserFacingException("目的地代码 " + code + " 不存在");
            }
        }
        String value = String.join(",", normalized);
        settings.set(PricingSettings.DESTINATION_HOT_CODES, SettingScope.GLOBAL, value, actor);
        Set<String> onSale = onSaleCodes();
        return normalized.stream().map(code -> resolveHot(code, onSale)).toList();
    }

    private GroupForm validateForCreate(GroupForm form) {
        if (form == null) {
            throw new UserFacingException("请填写区域组信息");
        }
        String rawCode = trimToNull(form.code());
        if (rawCode == null || !GROUP_CODE.matcher(rawCode).matches()) {
            throw new UserFacingException("区域组代码须为大写字母与数字，最长 32 位");
        }
        String code = rawCode.toUpperCase(Locale.ROOT);
        if (jdbc.sql("SELECT COUNT(*) FROM lr_region_group WHERE code = ?").param(code).query(Integer.class).single() > 0) {
            throw new UserFacingException("区域组代码 " + code + " 已存在");
        }
        if (jdbc.sql("SELECT COUNT(*) FROM lr_usage_region WHERE code = ?").param(code).query(Integer.class).single() > 0) {
            throw new UserFacingException(code + " 已是国家 / 地区代码");
        }
        return validatedForm(code, form);
    }

    private GroupForm validateForUpdate(GroupForm form) {
        return validatedForm(null, form);
    }

    private GroupForm validatedForm(String code, GroupForm form) {
        String nameZh = trimToNull(form.nameZh());
        if (nameZh == null) {
            throw new UserFacingException("请填写中文名");
        }
        if (nameZh.length() > 128) {
            throw new UserFacingException("中文名不超过 128 字");
        }
        String kind = form.kind() == null || form.kind().isBlank() ? "REGION_GROUP" : form.kind().strip().toUpperCase(Locale.ROOT);
        if (!GROUP_KINDS.contains(kind)) {
            throw new UserFacingException("类型只能是 REGION_GROUP 或 GLOBAL");
        }
        String nameEn = text(form.nameEn(), 128, "英文名");
        String continent = text(form.continent(), 32, "大洲");
        List<String> aliases = normalizeAliases(form.aliases());
        List<String> regionCodes = resolveRegionCodes(form.regionCodes());
        return new GroupForm(code, nameZh, kind, nameEn, aliases, continent, regionCodes);
    }

    private List<String> resolveRegionCodes(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new UserFacingException("至少选两个国家 / 地区");
        }
        LinkedHashSet<String> wanted = new LinkedHashSet<>();
        for (String r : raw) {
            String code = upperCode(r);
            if (code != null) {
                wanted.add(code);
            }
        }
        if (wanted.size() < 2) {
            throw new UserFacingException("至少选两个国家 / 地区");
        }
        Map<String, Long> ids = jdbc.sql("SELECT code, id FROM lr_usage_region WHERE code IN (:codes)").param("codes", wanted).query(CodeId.class).list()
                .stream().collect(Collectors.toMap(CodeId::code, CodeId::id));
        List<String> missing = wanted.stream().filter(c -> !ids.containsKey(c)).sorted().toList();
        if (!missing.isEmpty()) {
            throw new UserFacingException("没有国家 / 地区 " + missing.get(0));
        }
        return wanted.stream().sorted().toList();
    }

    private void insertMembers(long groupId, List<String> regionCodes) {
        Map<String, Long> ids = jdbc.sql("SELECT code, id FROM lr_usage_region WHERE code IN (:codes)").param("codes", regionCodes).query(CodeId.class).list()
                .stream().collect(Collectors.toMap(CodeId::code, CodeId::id));
        for (String code : regionCodes) {
            jdbc.sql("INSERT INTO lr_region_group_member (group_id, region_id) VALUES (?, ?)").params(groupId, ids.get(code)).update();
        }
    }

    private GroupRow requireGroup(long id) {
        return jdbc.sql("SELECT id, code, name_zh, kind, name_en, aliases, continent FROM lr_region_group WHERE id = ?").param(id).query(GroupRow.class)
                .optional().orElseThrow(() -> new UserFacingException("区域组不存在"));
    }

    private GroupView loadView(long id) {
        GroupRow row = requireGroup(id);
        return toView(row, memberCodes(id), listedCount(id));
    }

    private GroupView toView(GroupRow g, List<String> regionCodes, int listedSkuCount) {
        return new GroupView(g.id(), g.code(), g.nameZh(), g.kind(), g.nameEn(), splitAliases(g.aliases()), g.continent(), regionCodes, listedSkuCount);
    }

    private Map<Long, List<String>> memberCodesByGroup() {
        return jdbc.sql("""
                SELECT m.group_id AS groupId, r.code
                  FROM lr_region_group_member m JOIN lr_usage_region r ON r.id = m.region_id
                 ORDER BY r.code
                """).query(MemberCode.class).list().stream()
                .collect(Collectors.groupingBy(MemberCode::groupId, Collectors.mapping(MemberCode::code, Collectors.toList())));
    }

    private List<String> memberCodes(long groupId) {
        return jdbc.sql("""
                SELECT r.code FROM lr_region_group_member m JOIN lr_usage_region r ON r.id = m.region_id
                 WHERE m.group_id = ? ORDER BY r.code
                """).param(groupId).query(String.class).list();
    }

    private Map<Long, Integer> listedCounts() {
        return jdbc.sql("""
                SELECT region_group_id AS groupId, COUNT(*) AS cnt
                  FROM lr_sku_binding
                 WHERE sku_kind = 'NEW_CARD' AND listing_state = 'LISTED' AND region_group_id IS NOT NULL
                 GROUP BY region_group_id
                """).query(ListedRow.class).list().stream().collect(Collectors.toMap(ListedRow::groupId, ListedRow::cnt));
    }

    private int listedCount(long groupId) {
        return jdbc.sql("""
                SELECT COUNT(*) FROM lr_sku_binding
                 WHERE region_group_id = ? AND sku_kind = 'NEW_CARD' AND listing_state = 'LISTED'
                """).param(groupId).query(Integer.class).single();
    }

    private String groupJson(long id) {
        return jdbc.sql("""
                SELECT JSON_OBJECT(
                    'code', g.code,
                    'nameZh', g.name_zh,
                    'kind', g.kind,
                    'nameEn', g.name_en,
                    'aliases', g.aliases,
                    'continent', g.continent,
                    'regionCodes', (SELECT JSON_ARRAYAGG(r.code)
                                      FROM lr_region_group_member m JOIN lr_usage_region r ON r.id = m.region_id
                                     WHERE m.group_id = g.id ORDER BY r.code)
                )
                  FROM lr_region_group g WHERE g.id = ?
                """).param(id).query(String.class).single();
    }

    private List<String> hotCodesFromSettings() {
        String raw = settings.get(PricingSettings.DESTINATION_HOT_CODES);
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> codes = new ArrayList<>();
        for (String part : raw.split(",")) {
            String code = upperCode(part);
            if (code != null) {
                codes.add(code);
            }
        }
        return codes;
    }

    private List<String> normalizeHotCodes(List<String> codes) {
        if (codes == null) {
            return List.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String raw : codes) {
            String code = upperCode(raw);
            if (code != null) {
                out.add(code);
            }
        }
        return List.copyOf(out);
    }

    private HotDestination resolveHot(String code, Set<String> onSale) {
        var region = jdbc.sql("SELECT code, name_zh FROM lr_usage_region WHERE code = ?").param(code).query(UsageCode.class).optional();
        if (region.isPresent()) {
            return new HotDestination(code, region.get().nameZh(), Kind.COUNTRY.name(), onSale.contains(code));
        }
        GroupRow group = jdbc.sql("SELECT id, code, name_zh, kind, name_en, aliases, continent FROM lr_region_group WHERE code = ?").param(code)
                .query(GroupRow.class).optional().orElseThrow();
        String kind = "GLOBAL".equals(group.kind()) ? Kind.GLOBAL.name() : Kind.REGION_GROUP.name();
        return new HotDestination(code, group.nameZh(), kind, onSale.contains(code));
    }

    private boolean codeExists(String code) {
        if (jdbc.sql("SELECT COUNT(*) FROM lr_usage_region WHERE code = ?").param(code).query(Integer.class).single() > 0) {
            return true;
        }
        return jdbc.sql("SELECT COUNT(*) FROM lr_region_group WHERE code = ?").param(code).query(Integer.class).single() > 0;
    }

    private Set<String> onSaleCodes() {
        return destinations.list("").stream().map(DestinationView::code).collect(Collectors.toSet());
    }

    private static List<String> normalizeAliases(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String item : raw) {
            if (item == null) {
                continue;
            }
            String trimmed = item.strip();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        String joined = String.join(",", out);
        if (joined.length() > ALIASES_MAX) {
            throw new UserFacingException("别名合计最长 512 字");
        }
        return List.copyOf(out);
    }

    private static String joinAliases(List<String> aliases) {
        return aliases == null || aliases.isEmpty() ? null : String.join(",", aliases);
    }

    private static List<String> splitAliases(String aliases) {
        if (aliases == null || aliases.isBlank()) {
            return List.of();
        }
        return Arrays.stream(aliases.split("[,，]")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    private static String text(String raw, int max, String label) {
        String s = trimToNull(raw);
        if (s != null && s.length() > max) {
            throw new UserFacingException(label + "不超过 " + max + " 字");
        }
        return s;
    }

    private static String blankToNull(String s) {
        return trimToNull(s);
    }

    private static String upperCode(String raw) {
        String s = trimToNull(raw);
        return s == null ? null : s.toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private record RegionRow(long id, String code, String nameZh, String continent) {
    }

    private record CodeId(String code, long id) {
    }

    private record MemberCode(long groupId, String code) {
    }

    private record ListedRow(long groupId, int cnt) {
    }

    private record UsageCode(String code, String nameZh) {
    }
}