
package ec.edu.ups.upsglam.validation;

import ec.edu.ups.upsglam.exception.InputValidationException;
import ec.edu.ups.upsglam.model.ValidatedFilter;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FilterInputValidatorTest {

    private final FilterInputValidator validator =
            new FilterInputValidator();

    private void assertRejected(

            String filter,

            Double opacity,

            Double logoWidth,

            int expectedStatus,

            String expectedCode

    ) {

        InputValidationException exception =
                assertThrows(

                        InputValidationException.class,

                        () -> validator.validate(
                                filter,
                                opacity,
                                logoWidth
                        )
                );

        assertEquals(
                expectedStatus,
                exception.getHttpStatus()
        );

        assertEquals(
                expectedCode,
                exception.getCode()
        );
    }

    // 01 - Filtros convencionales permitidos

    @Test
    void acceptsStandardFilters() {

        for (String filter : List.of(

                "mean",
                "sharpen",
                "laplacian",
                "gaussian",
                "sepia"

        )) {

            ValidatedFilter result =
                    validator.validate(filter, null, null);

            assertEquals(filter, result.filter());

            assertNull(result.opacity());

            assertNull(result.logoWidth());
        }
    }

    // 02 - Parametros UPS predeterminados

    @Test
    void acceptsUpsDefaults() {

        ValidatedFilter result =
                validator.validate("ups", null, null);

        assertEquals("ups", result.filter());

        assertEquals(0.85, result.opacity(), 0.000001);

        assertEquals(0.25, result.logoWidth(), 0.000001);
    }

    // 03 - Parametros UPS personalizados

    @Test
    void acceptsCustomUpsParameters() {

        ValidatedFilter result =
                validator.validate("ups", 0.60, 0.30);

        assertEquals(0.60, result.opacity(), 0.000001);

        assertEquals(0.30, result.logoWidth(), 0.000001);
    }

    // 04 - Limites inferiores permitidos

    @Test
    void acceptsMinimumParameters() {

        assertDoesNotThrow(

                () -> validator.validate(
                        "ups", 0.0, 0.05
                )
        );
    }

    // 05 - Limites superiores permitidos

    @Test
    void acceptsMaximumParameters() {

        assertDoesNotThrow(

                () -> validator.validate(
                        "ups", 1.0, 0.50
                )
        );
    }

    // 06 - Filtro desconocido

    @Test
    void rejectsUnknownFilter() {

        assertRejected(

                "unknown", null, null,

                422, "INVALID_FILTER"
        );
    }

    // 07 - Filtro ausente

    @Test
    void rejectsNullFilter() {

        assertRejected(

                null, null, null,

                422, "INVALID_FILTER"
        );
    }

    // 08 - Filtro vacio

    @Test
    void rejectsEmptyFilter() {

        assertRejected(

                "", null, null,

                422, "INVALID_FILTER"
        );
    }

    // 09 - Opacidad en filtro convencional

    @Test
    void rejectsUnexpectedOpacity() {

        assertRejected(

                "mean", 0.85, null,

                400, "INVALID_PARAMETERS"
        );
    }

    // 10 - Ancho de logo en filtro convencional

    @Test
    void rejectsUnexpectedLogoWidth() {

        assertRejected(

                "gaussian", null, 0.25,

                400, "INVALID_PARAMETERS"
        );
    }

    // 11 - Opacidad negativa

    @Test
    void rejectsNegativeOpacity() {

        assertRejected(

                "ups", -0.01, 0.25,

                422, "INVALID_OPACITY"
        );
    }

    // 12 - Opacidad superior al maximo

    @Test
    void rejectsExcessiveOpacity() {

        assertRejected(

                "ups", 1.01, 0.25,

                422, "INVALID_OPACITY"
        );
    }

    // 13 - Opacidad NaN

    @Test
    void rejectsNanOpacity() {

        assertRejected(

                "ups", Double.NaN, 0.25,

                422, "INVALID_OPACITY"
        );
    }

    // 14 - Opacidad infinita

    @Test
    void rejectsInfiniteOpacity() {

        assertRejected(

                "ups", Double.POSITIVE_INFINITY, 0.25,

                422, "INVALID_OPACITY"
        );
    }

    // 15 - Logo demasiado pequeno

    @Test
    void rejectsSmallLogoWidth() {

        assertRejected(

                "ups", 0.85, 0.049,

                422, "INVALID_LOGO_WIDTH"
        );
    }

    // 16 - Logo demasiado grande

    @Test
    void rejectsLargeLogoWidth() {

        assertRejected(

                "ups", 0.85, 0.51,

                422, "INVALID_LOGO_WIDTH"
        );
    }

    // 17 - Ancho NaN

    @Test
    void rejectsNanLogoWidth() {

        assertRejected(

                "ups", 0.85, Double.NaN,

                422, "INVALID_LOGO_WIDTH"
        );
    }

    // 18 - Ancho infinito

    @Test
    void rejectsInfiniteLogoWidth() {

        assertRejected(

                "ups", 0.85, Double.POSITIVE_INFINITY,

                422, "INVALID_LOGO_WIDTH"
        );
    }
}
