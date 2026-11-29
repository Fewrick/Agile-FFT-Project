package arithmetic

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec
import scala.util.Random

class LinearInterpolationMulTest
    extends AnyFlatSpec
    with ChiselScalatestTester {

    behavior of "LinearInterpolationMul"

    private val dataWidth = 8
    private val minValue = -(1 << (dataWidth - 1))
    private val maxValue = (1 << (dataWidth - 1)) - 1

    // Independent reference model.
    // floorDiv matches the arithmetic right shift for negative values.
    private def reference(a: Int, b: Int, index: Int, overlapSamples: Int): Int = {
        Math.floorDiv((overlapSamples - index) * a + index * b, overlapSamples)
    }

    private def check(
        dut: LinearInterpolationMul,
        a: Int,
        b: Int,
        index: Int,
        overlapSamples: Int
    ): Unit = {
        val expected = reference(a, b, index, overlapSamples)

        dut.io.a.poke(a.S)
        dut.io.b.poke(b.S)
        dut.io.index.poke(index.U)

        dut.io.out.expect(expected.S, s"a=$a, b=$b, index=$index, overlap=$overlapSamples")
    }

    for (samples <- Seq(32, 64, 128, 256, 512, 1024)) {

        val overlapSamples = samples / 2

        it should s"handle boundary cases for samples=$samples" in {
            test(new LinearInterpolationMul(dataWidth, samples, overlapSamples)) { dut =>
                val values = Seq(
                    minValue,
                    minValue + 1,
                    -64,
                    -1,
                    0,
                    1,
                    64,
                    maxValue - 1,
                    maxValue
                )

                for { a <- values; b <- values; index <- 0 until overlapSamples } {
                    check(dut, a, b, index, overlapSamples)
                }
            }
        }

        it should s"match random inputs for samples=$samples" in {
            test(new LinearInterpolationMul(dataWidth, samples, overlapSamples)) { dut =>
                val random = new Random(42)
                for (_ <- 0 until 2000) {
                    val a = random.nextInt(256) + minValue
                    val b = random.nextInt(256) + minValue
                    val index = random.nextInt(overlapSamples)
                    check(dut, a, b, index, overlapSamples)
                }
            }
        }
    }
}