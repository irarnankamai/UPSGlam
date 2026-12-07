
extern "C" __global__
void laplacian_filter(
    const float* input,
    float* output,
    const int width,
    const int height
) {
    const int x = blockIdx.x * blockDim.x + threadIdx.x;
    const int y = blockIdx.y * blockDim.y + threadIdx.y;

    if (x >= width || y >= height) {
        return;
    }

    const int left = max(0, x - 1);
    const int right = min(width - 1, x + 1);
    const int top = max(0, y - 1);
    const int bottom = min(height - 1, y + 1);

    for (int c = 0; c < 3; c++) {

        const int index = (y * width + x) * 3 + c;

        const float center = input[index];

        const float north =
            input[(top * width + x) * 3 + c];

        const float south =
            input[(bottom * width + x) * 3 + c];

        const float west =
            input[(y * width + left) * 3 + c];

        const float east =
            input[(y * width + right) * 3 + c];

        const float result =
            4.0f * center - north - south - west - east;

        output[index] = result;
    }
}
