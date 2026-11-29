
package dsp

import util.SignalTestUtils.wrapSigned
import util.FrequencyMaskReference.maskIndex
import util.SignalTestUtils.wrapSigned
import chisel3._
import chisel3.util.log2Ceil
import chiseltest._
import chiseltest.simulator.VerilatorBackendAnnotation
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import cosimulation.{ComplexValue, FFTRadix2}


import scala.util.Random

class FFTDspTest extends AnyFlatSpec with ChiselScalatestTester with Matchers {
  behavior of "FFTDsp"

  def saturateSigned(value: Int, width: Int): Int = {
    val min = -(1 << (width - 1))
    val max = (1 << (width - 1)) - 1

    math.max(min, math.min(max, value))
  }

  val samples = 32
  val bands = 16
  val inputWidth = 8
  val maxCycles = 10000
  val random = new Random(42)

  // --------------------------------------------------
  // Software reference for the frequency mask
  // --------------------------------------------------

  def applyMask(fft: Seq[ComplexValue], mask: Int): Seq[ComplexValue] = {
    require(fft.length == samples)
    fft.zipWithIndex.map { case (bin, k) =>
      val enabled = ((mask >> maskIndex(k, samples, bands)) & 1) == 1
      if (enabled) bin else ComplexValue(0, 0)
    }
  }

  // --------------------------------------------------
  // Complete software DSP reference
  // --------------------------------------------------

  def referenceDSP(input: Seq[Int], mask: Int): Seq[Int] = {
    val fft = FFTRadix2.fft(input)
    val filtered = applyMask(fft, mask)
    val ifft = FFTRadix2.ifft(filtered)
    ifft
  }

  // --------------------------------------------------
  // Hardware test
  // --------------------------------------------------

  it should "blend overlapping IFFT frames and discard history for a new sequence" in {
    val overlap = samples / 2
    test(new FFTDsp(inputWidth, samples, bands, overlap))
      .withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
        dut.io.start.poke(false.B)
        dut.io.writeEn.poke(false.B)
        dut.io.readEn.poke(false.B)
        dut.io.readAddr.poke(0.U)
        dut.io.writeAddr.poke(0.U)
        dut.io.writeData.poke(0.S)
        dut.io.mask.poke(0.U)
        dut.io.firstFrame.poke(true.B)
        dut.clock.step()

        val rng = new Random(123)
        val signal = Seq.fill(samples * 4)(rng.nextInt(256) - 128)
        var previous = Seq.empty[Int]
        for (frame <- 0 until 5) {
          val input = signal.slice(frame * (samples - overlap), frame * (samples - overlap) + samples)
          val mask = Seq(0xFFFF, 0x00FF, 0x0000, 0xFFFF, 0xAAAA)(frame)
          val first = frame == 0 || frame == 3
          val raw = referenceDSP(input, mask).map(v => saturateSigned(v, inputWidth))
          val expected = raw.zipWithIndex.map { case (b, i) =>
            if (!first && i < overlap) {
              val a = previous(samples - overlap + i)
              a + ((i * (b - a)) >> log2Ceil(overlap))
            } else b
          }
          for ((value, i) <- input.zipWithIndex) {
            dut.io.writeEn.poke(true.B)
            dut.io.writeAddr.poke(i.U)
            dut.io.writeData.poke(value.S)
            dut.clock.step()
          }
          dut.io.writeEn.poke(false.B)
          dut.io.firstFrame.poke(first.B)
          dut.io.mask.poke(mask.U)
          dut.io.start.poke(true.B)
          dut.clock.step()
          dut.io.start.poke(false.B)
          var cycles = 0
          while (!dut.io.done.peek().litToBoolean && cycles < maxCycles) {
            dut.clock.step()
            cycles += 1
          }
          dut.io.done.expect(true.B)
          dut.io.busy.expect(false.B)
          for ((value, i) <- expected.zipWithIndex) {
            dut.io.readEn.poke(true.B)
            dut.io.readAddr.poke(i.U)
            dut.clock.step()
            withClue(s"Frame $frame, sample $i: ") {
              dut.io.readData.expect(value.S)
            }
          }
          dut.io.readEn.poke(false.B)
          dut.clock.step(3)
          previous = raw
        }
      }
  }

  it should "correctly perform FFT, filtering and IFFT" in {

    test(new FFTDsp(inputWidth, samples, bands))
      .withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>

      // Initialize inputs
      dut.io.firstFrame.poke(true.B)
      dut.io.writeEn.poke(false.B)
      dut.io.writeAddr.poke(0.U)
      dut.io.writeData.poke(0.S)

      dut.io.start.poke(false.B)
      dut.io.readEn.poke(false.B)
      dut.io.readAddr.poke(0.U)

      dut.io.mask.poke(0.U)

      dut.clock.step()

      // Test masks
      val masks = Seq(
        0xFFFF, // All bins enabled
        0x0000, // All bins disabled
        0x0001, // First mirrored pair
        0x8000, // Last mirrored pair
        0x00FF, // Lower 8 mask bits enabled
        0xFF00, // Upper 8 mask bits enabled
        0xAAAA, // Alternating
        0x5555, // Alternating inverse
        0x0F0F, // Groups
        0xF0F0
      ) ++ Seq.fill(10)(random.nextInt(1 << 16))

      for ((mask, iteration) <- masks.zipWithIndex) {

        // Signed 8-bit random input
        val inputData = Seq.fill(samples)(random.nextInt(256) - 128)

        // Expected output from software model
        val expected = referenceDSP(inputData, mask).map(v => saturateSigned(v, inputWidth))

        // -------------------------
        // Write input samples
        // -------------------------

        for (i <- 0 until samples) {
          dut.io.writeEn.poke(true.B)
          dut.io.writeAddr.poke(i.U)
          dut.io.writeData.poke(inputData(i).S)
          dut.clock.step()
        }

        dut.io.writeEn.poke(false.B)

        // -------------------------
        // Start DSP
        // -------------------------

        dut.io.mask.poke(mask.U)

        dut.io.start.poke(true.B)
        dut.clock.step()
        dut.io.start.poke(false.B)

        // -------------------------
        // Wait for completion
        // -------------------------

        var cycles = 0

        while (!dut.io.done.peek().litToBoolean && cycles < maxCycles) {
          dut.clock.step()
          cycles += 1
        }

        withClue(s"Iteration $iteration, mask 0x${mask.toHexString}: ") {
          dut.io.done.expect(true.B)
        }

        dut.io.busy.expect(false.B)

        // -------------------------
        // Read and verify output
        // -------------------------

        for (i <- 0 until samples) {
          dut.io.readEn.poke(true.B)
          dut.io.readAddr.poke(i.U)

          // SyncReadMem read latency
          dut.clock.step()

          val actual = dut.io.readData.peek().litValue.toInt

          withClue(s"Iteration $iteration, " + s"mask 0x${mask.toHexString}, " + s"sample $i: ") {
            actual shouldBe expected(i)
          }
        }

        dut.io.readEn.poke(false.B)
        dut.clock.step()
      }
    }
  }
}
