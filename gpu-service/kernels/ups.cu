
extern "C" __global__
void ups_filter(
    const float* input,
    float* output,
    const float* logo,
    const int width,
    const int height,
    const int logo_width,
    const int logo_height,
    const int offset_x,
    const int offset_y,
    const float opacity
) {
    // Coordenadas globales del pixel.
    const int x = blockIdx.x * blockDim.x + threadIdx.x;
    const int y = blockIdx.y * blockDim.y + threadIdx.y;

    // Proteccion de los limites de la imagen.
    if (x >= width || y >= height) {
        return;
    }

    const int image_index = (y * width + x) * 3;

    // Coordenadas relativas al logotipo.
    const int lx = x - offset_x;
    const int ly = y - offset_y;

    // Determinar si el pixel pertenece al logotipo.
    const bool inside_logo =
        lx >= 0 &&
        ly >= 0 &&
        lx < logo_width &&
        ly < logo_height;

    // Conservar los pixeles fuera del logotipo.
    if (!inside_logo) {

        for (int c = 0; c < 3; c++) {
            output[image_index + c] =
                input[image_index + c];
        }

        return;
    }

    // El logotipo contiene cuatro canales RGBA.
    const int logo_index =
        (ly * logo_width + lx) * 4;

    // Calcular la transparencia efectiva.
    const float alpha =
        fminf(
            1.0f,
            fmaxf(
                0.0f,
                (logo[logo_index + 3] / 255.0f)
                * opacity
            )
        );

    // Composicion alfa de los canales RGB.
    for (int c = 0; c < 3; c++) {

        const float original =
            input[image_index + c];

        const float overlay =
            logo[logo_index + c];

        output[image_index + c] =
            (1.0f - alpha) * original
            + alpha * overlay;
    }
}
