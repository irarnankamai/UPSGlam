
extern "C" __global__
void sepia_filter(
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

    const int index = (y * width + x) * 3;

    const float r = input[index];
    const float g = input[index + 1];
    const float b = input[index + 2];

    output[index] =
        0.393f * r + 0.769f * g + 0.189f * b;

    output[index + 1] =
        0.349f * r + 0.686f * g + 0.168f * b;

    output[index + 2] =
        0.272f * r + 0.534f * g + 0.131f * b;
}
