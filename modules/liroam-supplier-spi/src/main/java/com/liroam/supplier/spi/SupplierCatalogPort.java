package com.liroam.supplier.spi;

import java.util.List;

/**
 * 供应商远端目录发现、在线建包与空卡池拉取契约（按 {@code lr_supplier.adapter_key} 严格隔离）。
 * <p>
 * 未对接远端目录的供应商由 {@link SupplierAdapter#catalog()} 返回 {@code Optional.empty()}，
 * 管理后台自动回退为手动录入编码与 CSV 导入，多供应商互不干扰。
 */
public interface SupplierCatalogPort {

    /**
     * @param canListPackages        是否支持实时拉取远端已有流量包
     * @param canCreatePackage       是否支持在后台直接在线创建远端流量包
     * @param canListProfileOptions  是否支持实时拉取远端服务配置项（如 {@code svcCode}）
     * @param canCreateProfileOption 是否支持在后台直接在线创建远端服务配置项（如 {@code svcCode}）
     * @param canSyncIdleCards       是否支持从远端拉取未开订空闲卡入池
     * @param optionKeys             支持的附加参数键名列表（如 {@code ["svcCode"]}）
     */
    record CatalogCapabilities(boolean canListPackages, boolean canCreatePackage, boolean canListProfileOptions,
            boolean canCreateProfileOption, boolean canSyncIdleCards, List<String> optionKeys) {

        public CatalogCapabilities(boolean canListPackages, boolean canCreatePackage, boolean canListProfileOptions,
                boolean canSyncIdleCards, List<String> optionKeys) {
            this(canListPackages, canCreatePackage, canListProfileOptions, canCreatePackage && canListProfileOptions,
                    canSyncIdleCards, optionKeys);
        }

        public static final CatalogCapabilities NONE = new CatalogCapabilities(false, false, false, false, false, List.of());
    }

    /**
     * 远端流量包描述。
     *
     * @param packageCode  上游套餐编码（写入 {@code lr_supplier_offering.upstream_package_code}）
     * @param name         套餐名称
     * @param dataMb       流量配额（MB；无限量时为 null）
     * @param validityDays 有效天数（无固定天数时为 null）
     * @param areaCodes    覆盖的 ISO-2 国家/地区码或地区组码（大写，如 {@code ["JP"]}、{@code ["HK","MO"]}）
     */
    record RemotePackage(String packageCode, String name, Integer dataMb, Integer validityDays, List<String> areaCodes) {
    }

    /**
     * 远端服务配置项描述。
     *
     * @param optionKey 写入 {@code upstream_payload_json} 的键名（如 {@code "svcCode"}）
     * @param code      配置值（如 {@code "500"}、{@code "501"}）
     * @param name      配置名称（如 {@code "DataOnly(4G)"}、{@code "DataOnly(5G)"}）
     * @param services  支持的服务维度（如 {@code ["data"]}、{@code ["data","voice","sms"]}）
     * @param resTypes  适用的底层卡资源类型（如 {@code ["45407_D"]}、{@code ["45407"]}）
     */
    record RemoteProfileOption(String optionKey, String code, String name, List<String> services, List<String> resTypes) {
    }

    /**
     * 在远端在线新建服务配置项（Service Profile / {@code svcCode}）的请求参数。
     *
     * @param code         可选自定义服务配置码（留空时由上游或适配器分配）
     * @param name         配置名称/描述（如 {@code "5GDataVoiceSms"}）
     * @param pvrLbl       适用资源类型（如 {@code "45407"} / {@code "45407_D"}）
     * @param network4g    是否开启 4G 网络
     * @param network5g    是否开启 5G 网络
     * @param networks     网络制式列表（如 {@code ["4G","5G"]}，可与布尔开关互转）
     * @param data         是否开启数据流量服务
     * @param voice        是否开启语音通话服务
     * @param sms          是否开启短信服务
     * @param services     服务列表（如 {@code ["data","voice","sms"]}，可与布尔开关互转）
     * @param areaCodes    适用国家/地区码或区域群组（留空默认 {@code ["ALL"]}）
     */
    record CreateRemoteProfileCommand(String code, String name, String pvrLbl, Boolean network4g, Boolean network5g,
            List<String> networks, Boolean data, Boolean voice, Boolean sms, List<String> services, List<String> areaCodes) {

        public CreateRemoteProfileCommand(String name, String pvrLbl, Boolean network4g, Boolean network5g,
                Boolean data, Boolean voice, Boolean sms, List<String> areaCodes) {
            this(null, name, pvrLbl, network4g, network5g, null, data, voice, sms, null, areaCodes);
        }

        public CreateRemoteProfileCommand(String name, String pvrLbl, List<String> networks, List<String> services,
                List<String> areaCodes) {
            this(null, name, pvrLbl, null, null, networks, null, null, null, services, areaCodes);
        }

        public List<String> resolvedNetworks() {
            java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
            if (networks != null) {
                for (String n : networks) {
                    if (n != null && !n.isBlank()) {
                        set.add(n.strip().toUpperCase(java.util.Locale.ROOT));
                    }
                }
            }
            if (Boolean.TRUE.equals(network4g)) {
                set.add("4G");
            }
            if (Boolean.TRUE.equals(network5g)) {
                set.add("5G");
            }
            if (set.isEmpty() && network4g == null && network5g == null) {
                set.add("4G");
                set.add("5G");
            }
            return List.copyOf(set);
        }

        public List<String> resolvedServices() {
            java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
            if (services != null) {
                for (String s : services) {
                    if (s != null && !s.isBlank()) {
                        set.add(s.strip().toLowerCase(java.util.Locale.ROOT));
                    }
                }
            }
            if (Boolean.TRUE.equals(data)) {
                set.add("data");
            }
            if (Boolean.TRUE.equals(voice)) {
                set.add("voice");
            }
            if (Boolean.TRUE.equals(sms)) {
                set.add("sms");
            }
            if (set.isEmpty() && data == null && voice == null && sms == null) {
                set.add("data");
            }
            return List.copyOf(set);
        }

        public String resolvedPvrLbl() {
            if (pvrLbl != null && !pvrLbl.isBlank()) {
                return pvrLbl.strip();
            }
            List<String> svcs = resolvedServices();
            return (svcs.contains("voice") || svcs.contains("sms")) ? "45407" : "45407_D";
        }

        public List<String> resolvedAreaCodes() {
            if (areaCodes == null || areaCodes.isEmpty()) {
                return List.of("ALL");
            }
            List<String> cleaned = areaCodes.stream()
                    .filter(a -> a != null && !a.isBlank())
                    .map(a -> a.strip().toUpperCase(java.util.Locale.ROOT))
                    .distinct()
                    .toList();
            return cleaned.isEmpty() ? List.of("ALL") : cleaned;
        }
    }

    /**
     * 在远端在线新建流量包的规格请求（支持极简必填项与官方高级参数）。
     *
     * @param codeSuffix   编码后缀（如 {@code "JP-7D-5G"}；若已带客户前缀则直接使用，否则由适配器自动补客户前缀）
     * @param name         套餐名称（如 {@code "轻游日本7天5GB"}）
     * @param dataMb       流量配额（MB，须大于 0）
     * @param validityDays 有效天数（天，须大于 0）
     * @param areaCodes    适用 ISO-2 国家/地区码列表（支持单国或多国，如 {@code ["JP"]} 或 {@code ["SG","MY","TH"]}）
     * @param dTrim        计费周期模式（{@code 1} 自然日，{@code 0} 24小时制；默认 {@code 1}）
     * @param quotaType    流量类型（{@code 1} 总量包，{@code 2} 按日包；默认 {@code 1}）
     * @param fupEnabled   是否开启达量限速 FUP（默认 {@code false}）
     * @param fupSpeedKbps 达量后限速速率（kbps，如 {@code 128} / {@code 256} / {@code 512}；未开启或不限速时为 null）
     * @param apnSetting   APN 独立配置开关（默认 {@code false}）
     * @param cycleNum     计费周期数（默认 {@code 1}）
     */
    record CreatePackageSpec(String codeSuffix, String name, int dataMb, int validityDays, List<String> areaCodes,
            Integer dTrim, Integer quotaType, Boolean fupEnabled, Integer fupSpeedKbps, Boolean apnSetting, Integer cycleNum) {

        public CreatePackageSpec(String codeSuffix, String name, int dataMb, int validityDays, List<String> areaCodes) {
            this(codeSuffix, name, dataMb, validityDays, areaCodes, 1, 1, false, null, false, 1);
        }

        public int effectiveDTrim() {
            return dTrim != null && (dTrim == 0 || dTrim == 1) ? dTrim : 1;
        }

        public int effectiveQuotaType() {
            return quotaType != null && (quotaType == 1 || quotaType == 2) ? quotaType : 1;
        }

        public boolean effectiveFupEnabled() {
            return Boolean.TRUE.equals(fupEnabled) && fupSpeedKbps != null && fupSpeedKbps > 0;
        }

        public int effectiveFupSpeedKbps() {
            return effectiveFupEnabled() ? fupSpeedKbps : -1;
        }

        public boolean effectiveApnSetting() {
            return Boolean.TRUE.equals(apnSetting);
        }

        public int effectiveCycleNum() {
            return cycleNum != null && cycleNum > 0 ? cycleNum : 1;
        }
    }

    /**
     * 远端流量包创建命令（{@link CreatePackageSpec} 的语义同构封装，供外部调用）。
     */
    record CreateRemotePackageCommand(String codeSuffix, String name, int dataMb, int validityDays, List<String> areaCodes,
            Integer dTrim, Integer quotaType, Boolean fupEnabled, Integer fupSpeedKbps, Boolean apnSetting, Integer cycleNum) {

        public CreateRemotePackageCommand(String codeSuffix, String name, int dataMb, int validityDays, List<String> areaCodes) {
            this(codeSuffix, name, dataMb, validityDays, areaCodes, 1, 1, false, null, false, 1);
        }

        public CreatePackageSpec toSpec() {
            return new CreatePackageSpec(codeSuffix, name, dataMb, validityDays, areaCodes, dTrim, quotaType, fupEnabled,
                    fupSpeedKbps, apnSetting, cycleNum);
        }
    }

    /**
     * 远端未开订空闲卡。
     *
     * @param iccid        ICCID 卡号
     * @param form         卡形态（{@code "ESIM"} / {@code "PHYSICAL"} / {@code "SOFT"}）
     * @param resourceType 上游资源类型标识（如 {@code "45407_D"} / {@code "45407"}，可选）
     */
    record RemoteIdleCard(String iccid, String form, String resourceType) {

        @Override
        public String toString() {
            return "RemoteIdleCard[iccid=***, form=" + form + ", resourceType=" + resourceType + "]";
        }
    }

    /**
     * 上游全盘运行与卡状态监控汇总。
     *
     * @param totalCards        上游总卡数
     * @param idleCount         空闲未开订卡数（Idle）
     * @param provisionedCount  已预配待激活卡数（Provisioned）
     * @param activatedCount    使用中卡数（Activated）
     * @param suspendedCount    已停机卡数（Suspended）
     * @param totalDataMb       整体累计流量消耗（MB）
     * @param monthlyDataMb     当月流量消耗（MB）
     * @param totalVoiceMinutes 整体累计语音消耗（分钟）
     * @param totalSmsCount     整体累计短信消耗（条）
     * @param activePackageCount 远端活跃流量包数量
     */
    record UpstreamOverview(int totalCards, int idleCount, int provisionedCount, int activatedCount, int suspendedCount,
            long totalDataMb, long monthlyDataMb, long totalVoiceMinutes, long totalSmsCount, int activePackageCount) {

        public static final UpstreamOverview EMPTY = new UpstreamOverview(0, 0, 0, 0, 0, 0L, 0L, 0L, 0L, 0);
    }

    CatalogCapabilities catalogCapabilities();

    default boolean canCreateProfileOption() {
        return catalogCapabilities().canCreateProfileOption();
    }

    Outcome<List<RemotePackage>> listPackages();

    Outcome<List<RemoteProfileOption>> listProfileOptions();

    default Outcome<RemoteProfileOption> createProfileOption(CreateRemoteProfileCommand cmd) {
        return Outcome.rejected(Outcome.UNSUPPORTED, "该供应商不支持在线创建服务配置码");
    }

    Outcome<RemotePackage> createPackage(CreatePackageSpec spec);

    default Outcome<RemotePackage> createPackage(CreateRemotePackageCommand cmd) {
        return createPackage(cmd == null ? null : cmd.toSpec());
    }

    Outcome<List<RemoteIdleCard>> listIdleCards();

    default Outcome<UpstreamOverview> fetchUpstreamOverview() {
        return Outcome.ok(UpstreamOverview.EMPTY);
    }
}
