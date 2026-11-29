package fft

import chisel3._
import chisel3.util._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec
import dsp.FFTDsp
import scala.util.Random

// Feed the same frames to a reference DSP without overlap and the DUT.
class FFTDspCompareHarness(val samples: Int, val overlap: Int) extends Module {
    private val width = 8
    private val bands = 16
    private val addrWidth = log2Ceil(samples)

    val io = IO(new Bundle {
        val start = Input(Bool())
        val firstFrame = Input(Bool())
        val mask = Input(UInt(bands.W))
        val writeEn = Input(Bool())
        val writeAddr = Input(UInt(addrWidth.W))
        val writeData = Input(SInt(width.W))
        val readEn = Input(Bool())
        val readAddr = Input(UInt(addrWidth.W))
        val plainDone = Output(Bool())
        val overlapDone = Output(Bool())
        val plainData = Output(SInt(width.W))
        val overlapData = Output(SInt(width.W))
    })

    val plain = Module(new FFTDsp(width, samples, bands, 0))
    val blended = Module(new FFTDsp(width, samples, bands, overlap))

    for (dsp <- Seq(plain, blended)) {
        dsp.io.start := io.start
        dsp.io.firstFrame := io.firstFrame
        dsp.io.mask := io.mask
        dsp.io.writeEn := io.writeEn
        dsp.io.writeAddr := io.writeAddr
        dsp.io.writeData := io.writeData
        dsp.io.readEn := io.readEn
        dsp.io.readAddr := io.readAddr
    }

    io.plainDone := plain.io.done
    io.overlapDone := blended.io.done
    io.plainData := plain.io.readData
    io.overlapData := blended.io.readData
}

class FFTDspTest extends AnyFlatSpec with ChiselScalatestTester {
    behavior of "FFTDsp"

    private val samples = sys.props.getOrElse("samples", "32").toInt
    require(samples >= 8 && isPow2(samples))

    private val allPass = BigInt(0xffff)
    private val selective = BigInt(0x00ff)

    private def interpolate(a: Int, b: Int, i: Int, overlap: Int): Int =
        Math.floorDiv((overlap - i) * a + i * b, overlap)

    private def runFrame(
        dut: FFTDspCompareHarness,
        frame: Vector[Int],
        first: Boolean,
        mask: BigInt
    ): (Vector[Int], Vector[Int]) = {
        require(frame.length == samples)

        dut.io.start.poke(false.B)
        dut.io.readEn.poke(false.B)
        dut.io.firstFrame.poke(first.B)
        dut.io.mask.poke(mask.U)
        dut.io.writeEn.poke(true.B)

        for ((value, addr) <- frame.zipWithIndex) {
            dut.io.writeAddr.poke(addr.U)
            dut.io.writeData.poke(value.S)
            dut.clock.step()
        }

        dut.io.writeEn.poke(false.B)
        dut.io.start.poke(true.B)
        dut.clock.step()
        dut.io.start.poke(false.B)

        val timeout = 20 * samples * (log2Ceil(samples) + 1) + 100
        var cycles = 0
        while ((!dut.io.plainDone.peek().litToBoolean || !dut.io.overlapDone.peek().litToBoolean) && cycles < timeout) {
            dut.clock.step()
            cycles += 1
        }
        assert(cycles < timeout, s"FFTDsp timeout after $cycles cycles")
        dut.io.plainDone.expect(true.B)
        dut.io.overlapDone.expect(true.B)

        val raw = Vector.newBuilder[Int]
        val actual = Vector.newBuilder[Int]
        dut.io.readEn.poke(true.B)
        for (addr <- 0 until samples) {
            dut.io.readAddr.poke(addr.U)
            dut.clock.step() // synchronous RAM read
            raw += dut.io.plainData.peek().litValue.toInt
            actual += dut.io.overlapData.peek().litValue.toInt
        }
        dut.io.readEn.poke(false.B)
        (raw.result(), actual.result())
    }

    private def runSequence(dut: FFTDspCompareHarness, signal: Vector[Int], overlap: Int, mask: BigInt): Unit = {
        val hop = samples - overlap
        require(signal.length >= samples && (signal.length - samples) % hop == 0)
        val reconstructed = Array.ofDim[Int](signal.length)
        var previousRaw = Vector.empty[Int]
        var rawError = 0.0
        var rawCount = 0
        var rawNonzero = false

        for ((offset, frameNo) <- (0 to signal.length - samples by hop).zipWithIndex) {
            val input = signal.slice(offset, offset + samples)
            val (raw, actual) = runFrame(dut, input, frameNo == 0, mask)

            for (i <- 0 until samples) {
                val expected =
                    if (frameNo > 0 && i < overlap)
                        interpolate(previousRaw(hop + i), raw(i), i, overlap)
                    else raw(i)

                assert(actual(i) == expected,
                    s"overlap=$overlap mask=0x${mask.toString(16)} " +
                    s"frame=$frameNo local=$i global=${offset + i} " +
                    s"expected=$expected actual=${actual(i)} raw=${raw(i)}")

                // Subsequent frame heads overwrite the preceding tail.
                reconstructed(offset + i) = actual(i)
                rawError += math.abs(raw(i) - input(i))
                rawCount += 1
                rawNonzero = rawNonzero || raw(i) != 0
            }
            previousRaw = raw
        }

        if (mask == allPass) {
            assert(rawNonzero, "All-pass reference produced only zeros")
            val stitchedMAE = signal.indices.map(i => math.abs(reconstructed(i) - signal(i)).toDouble).sum / signal.length
            println(f"overlap=$overlap raw MAE=${rawError / rawCount}%.3f " + f"stitched MAE=$stitchedMAE%.3f LSB")
        }
    }

    for (overlap <- Seq(0, samples / 4, samples / 2)) {
        it should s"process consecutive frames with overlap=$overlap and samples=$samples" in {
            test(new FFTDspCompareHarness(samples, overlap)) { dut =>
                dut.clock.setTimeout(0)
                dut.io.start.poke(false.B)
                dut.io.writeEn.poke(false.B)
                dut.io.readEn.poke(false.B)
                dut.io.firstFrame.poke(false.B)
                dut.io.mask.poke(0.U)
                dut.io.writeAddr.poke(0.U)
                dut.io.writeData.poke(0.S)
                dut.io.readAddr.poke(0.U)

                val hop = samples - overlap
                val length = samples + 3 * hop
                val random = new Random(42)
                val signal = Vector.tabulate(length) { i =>
                    val t = i.toDouble / samples
                    math.round(48 * math.sin(2 * math.Pi * 1.3 * t) + 25 * math.sin(2 * math.Pi * 3.7 * t)).toInt + random.nextInt(17) - 8
                }

                runSequence(dut, signal, overlap, allPass)
                runSequence(dut, signal, overlap, selective)

                // Same nonzero frame twice, with and without firstFrame.
                val constant = Vector.fill(samples)(-48)
                val (rawA, firstA) = runFrame(dut, constant, true, allPass)
                val (rawB, nextB) = runFrame(dut, constant, false, allPass)
                assert(firstA == rawA)
                assert(rawA == rawB, "Non-overlap reference retained frame state")
                assert(rawB.exists(_ != 0), "All-pass reference did not preserve DC")
                for (i <- 0 until samples) {
                    val expected = if (i < overlap) interpolate(rawA(hop + i), rawB(i), i, overlap) else rawB(i)
                    assert(nextB(i) == expected, s"Repeated frame mismatch at $i")
                }

                // A new independent frame must not blend with a nonzero old tail.
                if (overlap > 0) {
                    assert(rawB.takeRight(overlap).exists(_ != 0), "Reset test requires a nonzero previous tail")
                }
                val zeros = Vector.fill(samples)(0)
                val (rawZero, actualZero) = runFrame(dut, zeros, true, allPass)
                assert(rawZero.forall(_ == 0), "Zero input was not preserved")
                assert(actualZero == rawZero, "firstFrame retained stale tail data")
            }
        }
    }
}
