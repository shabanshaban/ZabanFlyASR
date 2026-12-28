#include <cstdlib>
#include "voice.h"
#include <fstream>
#include <iostream>
#include <vector>
int main(int argc, char **argv) {
    if (argc < 4) {
        std::cerr << "usage: voice model.tzf.gz language-code recording.pcm ...\n";
        return 2;
    }
    try {
        zf::Engine asr(argv[1]);
        for (int i = 3; i < argc; i++) {
            std::ifstream input(argv[i], std::ios::binary);
            if (!input)
                throw std::runtime_error("Cannot open PCM");
            std::vector<int16_t> bytes(240001);
            input.read(reinterpret_cast<char *>(bytes.data()), bytes.size() * 2);
            if (input.gcount() % 2)
                throw std::runtime_error("Expected little-endian PCM16");
            std::cout << asr.transcribe(bytes.data(), input.gcount() / 2, argv[2],
                                        std::getenv("ZF_BEAM") ? std::atoi(std::getenv("ZF_BEAM")) : 1)
                      << std::endl;
        }
    } catch (const std::exception &e) {
        std::cerr << e.what() << "\n";
        return 1;
    }
}
