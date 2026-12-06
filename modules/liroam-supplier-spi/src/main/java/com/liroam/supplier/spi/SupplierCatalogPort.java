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
     * @param canListPackages       是否支持实时拉取远端已有流量包
     * @param canCreatePackage      是否支持在后台直接在线创建远端流量包
     * @param canListProfileOptions 是否支持实时拉取远端服务配置项（如 {@code svcCode}）
     * @param canSyncIdleCards      是否支持从远端拉取未开订空闲卡入池
     * @param optionKeys            支持的附加参数键名列表（如 {@code ["svcCode"]}）
     */
    record CatalogCapabilities(boolean canListPackages, boolean canCreatePackage, boolean canListProfileOptions,
            boolean canSyncIdleCards, List<String> optionKeys) {

        public static final CatalogCapabilities NONE = new CatalogCapabilities(false, false, false, false, List.of());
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
     * 在远端在线新建流量包的规格请求。
     *
     * @param codeSuffix   编码后缀（如 {@code "JP-7D-5G"}；若已带客户前缀则直接使用，否则由适配器自动补客户前缀）
     * @param name         套餐名称（如 {@code "轻游日本7天5GB"}）
     * @param dataMb       流量配额（MB，须大于 0）
     * @param validityDays 有效天数（天，须大于 0）
     * @param areaCodes    适用 ISO-2 国家/地区码列表（支持单国或多国，如 {@code ["JP"]} 或 {@code ["SG","MY","TH"]}）
     */
    record CreatePackageSpec(String codeSuffix, String name, int dataMb, int validityDays, List<String> areaCodes) {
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

    CatalogCapabilities catalogCapabilities();

    Outcome<List<RemotePackage>> listPackages();

    Outcome<List<RemoteProfileOption>> listProfileOptions();

    Outcome<RemotePackage> createPackage(CreatePackageSpec spec);

    Outcome<List<RemoteIdleCard>> listIdleCards();
}
