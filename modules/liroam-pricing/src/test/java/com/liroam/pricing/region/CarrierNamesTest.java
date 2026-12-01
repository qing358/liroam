package com.liroam.pricing.region;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class CarrierNamesTest {

    @Test
    void cleansWholesaleAndAllSuffixesParenthesesAndEdgePunctuation() {
        assertThat(CarrierNames.clean("CTM (& ALL)")).isEqualTo("CTM");
        assertThat(CarrierNames.clean("CelcomDigi (&ALL)")).isEqualTo("CelcomDigi");
        assertThat(CarrierNames.clean("Chunghwa ( & all )")).isEqualTo("Chunghwa");
        assertThat(CarrierNames.clean("TRUE (DTAC) (& ALL)")).isEqualTo("TRUE (DTAC)");
        assertThat(CarrierNames.clean("TRUE(DTAC) (& all)")).isEqualTo("TRUE (DTAC)");
        assertThat(CarrierNames.clean("XL  ( Excelcom ) /")).isEqualTo("XL (Excelcom)");
        assertThat(CarrierNames.clean("Cellcard (CamGSM) (& ALL)")).isEqualTo("Cellcard (CamGSM)");
        assertThat(CarrierNames.clean("IAM (Maroc Telecom) (& ALL)")).isEqualTo("IAM (Maroc Telecom)");
        assertThat(CarrierNames.clean("life:) (Belarusian Telecom)")).isEqualTo("life:) (Belarusian Telecom)");
        assertThat(CarrierNames.clean("SingTel & ALL")).isEqualTo("SingTel");
        assertThat(CarrierNames.clean(" / - / ")).isEmpty();
        assertThat(CarrierNames.clean("-")).isEmpty();
        assertThat(CarrierNames.clean(null)).isEmpty();
    }

    @Test
    void deduplicatesCaseInsensitivelyPreferringCanonicalCamelOrUpperCase() {
        List<String> cleaned = CarrierNames.cleanAll(List.of(
                "CTM (& ALL)", "CTM",
                "Mobicom", "MobiCom (& ALL)",
                "TRUE(DTAC) (& all)", "TRUE (DTAC)",
                "SoftBank (& ALL)", "Softbank",
                "-", "   "));
        assertThat(cleaned).containsExactly("CTM", "MobiCom", "SoftBank", "TRUE (DTAC)");
    }
}
