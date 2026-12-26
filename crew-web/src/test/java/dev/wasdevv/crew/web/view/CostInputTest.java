package dev.wasdevv.crew.web.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.domain.DomainException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CostInputTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "0 | 0", "0,00 | 0", "0,000001 | 1", "0.0123 | 12300", "0.123 | 123000", "US$ 1,234 | 1234000",
        " 12.5 | 12500000", "1000 | 1000000000", "1.2345 | 1234500"
    })
    void readsDollarsWithCommaOrPoint(String typed, long micros) {
        assertThat(CostInput.parse(typed).micros()).isEqualTo(micros);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", value = {
        "null | cost.required", "'  ' | cost.required", "US$ | cost.required", "1.234 | cost.ambiguous",
        "-1 | cost.unreadable", "0,1234567 | cost.unreadable", "1.000,00 | cost.unreadable",
        ",5 | cost.unreadable", "1e3 | cost.unreadable", "99999999 | cost.unreadable", "٣ | cost.unreadable"
    })
    void refusesWithAReason(String typed, String code) {
        assertThatThrownBy(() -> CostInput.parse(typed))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
