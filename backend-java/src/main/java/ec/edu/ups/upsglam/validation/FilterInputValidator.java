
package ec.edu.ups.upsglam.validation;

import ec.edu.ups.upsglam.exception.InputValidationException;
import ec.edu.ups.upsglam.model.ValidatedFilter;

import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class FilterInputValidator {

    private static final Set<String> FILTERS = Set.of(

            "mean",

            "sharpen",

            "laplacian",

            "gaussian",

            "sepia",

            "ups"
    );

    private static final double DEFAULT_OPACITY = 0.85;

    private static final double DEFAULT_LOGO_WIDTH = 0.25;

    public ValidatedFilter validate(

            String filter,

            Double opacity,

            Double logoWidth

    ) {

        if (filter == null || !FILTERS.contains(filter)) {

            throw new InputValidationException(

                    422,

                    "INVALID_FILTER",

                    "Filtro no permitido"
            );
        }

        if (!"ups".equals(filter)) {

            if (opacity != null || logoWidth != null) {

                throw new InputValidationException(

                        400,

                        "INVALID_PARAMETERS",

                        "Parametros exclusivos del filtro UPS"
                );
            }

            return new ValidatedFilter(
                    filter,
                    null,
                    null
            );
        }

        double finalOpacity = opacity == null

                ? DEFAULT_OPACITY

                : opacity;

        double finalLogoWidth = logoWidth == null

                ? DEFAULT_LOGO_WIDTH

                : logoWidth;

        if (!Double.isFinite(finalOpacity)

                || finalOpacity < 0.0

                || finalOpacity > 1.0) {

            throw new InputValidationException(

                    422,

                    "INVALID_OPACITY",

                    "La opacidad debe estar entre 0 y 1"
            );
        }

        if (!Double.isFinite(finalLogoWidth)

                || finalLogoWidth < 0.05

                || finalLogoWidth > 0.50) {

            throw new InputValidationException(

                    422,

                    "INVALID_LOGO_WIDTH",

                    "El ancho relativo debe estar entre 0.05 y 0.50"
            );
        }

        return new ValidatedFilter(

                filter,

                finalOpacity,

                finalLogoWidth
        );
    }
}
