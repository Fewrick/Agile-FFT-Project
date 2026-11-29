package fft

import chisel3._
import chisel3.util._
import interfaces._

class IFFTSeq(val outputWidth: Int, val samples: Int) extends Module {
    require(outputWidth > 0)
    require(samples >= 2 && isPow2(samples))

    val stages = log2Ceil(samples)
    val inputWidth = outputWidth + stages

    val io = IO(new Bundle {
        val in = Flipped(new DSPIO(new ComplexSample(inputWidth)))
        val out = new DSPIO(new ComplexSample(outputWidth))
    })

    def saturate(value: SInt): SInt = {
        val max = ((BigInt(1) << (outputWidth - 1)) - 1).S(outputWidth.W)
        val min = (-(BigInt(1) << (outputWidth - 1))).S(outputWidth.W)
        Mux(value > max, max, Mux(value < min, min, value(outputWidth - 1, 0).asSInt))
    }

    val core = Module(new Radix2Seq(outputWidth, samples, inverse = true))
    core.io.in <> io.in
    io.out.data.re := saturate(core.io.out.data.re)
    io.out.data.im := saturate(core.io.out.data.im)
    io.out.valid := core.io.out.valid
    core.io.out.ready := io.out.ready
}
