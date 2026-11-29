package arithmetic

import chisel3._
import chisel3.util._

class LinearInterpolationMul(val dataWidth: Int, val samples: Int, val overlapSamples: Int) extends Module {
    require(isPow2(samples))
    require(isPow2(overlapSamples))
    require(overlapSamples >= 2)
    require(overlapSamples <= samples / 2)

    private val shift = log2Ceil(overlapSamples)

    val io = IO(new Bundle {
        val a = Input(SInt(dataWidth.W))
        val b = Input(SInt(dataWidth.W))
        val index = Input(UInt(shift.W))
        val out = Output(SInt(dataWidth.W))
    })

    val diff = io.b -& io.a

    // Zero-extend to preserve the unsigned index value.
    val indexSigned = Cat(0.U(1.W), io.index).asSInt

    val weighted = diff * indexSigned

    io.out := io.a +& (weighted >> shift)
}