
package dsp

import chisel3._
import chisel3.util._
import fft.{FFTSeq, IFFTSeq}
import filter.BandpassFilter
import arithmetic.LinearInterpolationMul

/** With overlap enabled, consecutive input frames must have hop size
  * samples - overlapSamples. Read all samples from the first output frame;
  * subsequent heads replace the preceding frame's tail in the destination.
  * Assert firstFrame with start to begin an independent sequence.
  */
class FFTDsp(override val inputDataWidth: Int, override val samples: Int, override val bands: Int, val overlapSamples: Int = 0) extends DspTop(inputDataWidth, samples, SInt(inputDataWidth.W), bands) {
    require(samples >= 2 && isPow2(samples))
    require(overlapSamples == 0 || (overlapSamples >= 2 && isPow2(overlapSamples) && overlapSamples <= samples / 2))

    val firstFrame = IO(Input(Bool()))

    val fftWidth = inputDataWidth + log2Ceil(samples)

    // Processing modules
    val fft = Module(new FFTSeq(inputDataWidth, samples))
    val filter = Module(new BandpassFilter(fftWidth, samples, bands))
    val ifft = Module(new IFFTSeq(inputDataWidth, samples))

    // Input and output memories
    val memIn = SyncReadMem(samples, SInt(inputDataWidth.W), SyncReadMem.ReadFirst)
    val memOut = SyncReadMem(samples, SInt(inputDataWidth.W), SyncReadMem.ReadFirst)

    // FSM
    object State extends ChiselEnum {
        val IDLE, READ, SEND, DRAIN, DONE = Value
    }
    import State._

    val state = RegInit(IDLE)

    // Counters
    val inputIndex = RegInit(0.U(inputAddrWidth.W))
    val filterIndex = RegInit(0.U(log2Ceil(samples).W))
    val outputIndex = RegInit(0.U(outputAddrWidth.W))

    val outputComplete = RegInit(false.B)
    val lastIndex = (samples - 1).U

    // Control signals
    val busy = state =/= IDLE && state =/= DONE
    val done = state === DONE

    io.busy := busy
    io.done := done

    // -------------------------
    // Input memory write
    // -------------------------

    when(io.writeEn && !busy && !io.start) {
        memIn.write(io.writeAddr, io.writeData)
    }

    // -------------------------
    // Input memory -> FFT
    // -------------------------

    fft.io.in.data := memIn.read(
        inputIndex,
        state === READ
    )

    fft.io.in.valid := state === SEND

    // -------------------------
    // FFT -> Filter
    // -------------------------

    filter.io.mask := io.mask
    filter.io.freqIndex := filterIndex
    filter.io.in := fft.io.out.data

    // -------------------------
    // Filter -> IFFT
    // -------------------------

    ifft.io.in.data := filter.io.out
    ifft.io.in.valid := fft.io.out.valid && busy

    // Backpressure from IFFT to FFT
    fft.io.out.ready := ifft.io.in.ready && busy

    // Advance filter index only when
    // a frequency sample is transferred
    when(fft.io.out.fire) {
        when(filterIndex === lastIndex) {
            filterIndex := 0.U
        }.otherwise {
            filterIndex := filterIndex + 1.U
        }
    }

    // -------------------------
    // IFFT -> Output memory
    // -------------------------

    ifft.io.out.ready := busy

    val fire = ifft.io.out.fire

    val pcmSample = Wire(SInt(inputDataWidth.W))
    pcmSample := ifft.io.out.data.re

    // -------------------------
    // Pipeline stage 1: Capture
    // -------------------------

    val s1Valid = RegNext(fire, false.B)
    val s1Addr = RegEnable(outputIndex, fire)
    val s1Sample = RegEnable(pcmSample, fire)

    val outputSample = WireDefault(s1Sample)

    if (overlapSamples > 0) {
        val tail = Reg(Vec(overlapSamples, SInt(inputDataWidth.W)))
        val hasTail = RegInit(false.B)
        val overlapWidth = log2Ceil(overlapSamples)
        val overlapIndex =outputIndex(overlapWidth - 1, 0)

        // Register interpolation operands and control.
        val s1Tail = RegEnable(tail(overlapIndex), fire)
        val s1Index = s1Addr(overlapWidth - 1, 0)
        val s1Blend = RegEnable(hasTail && outputIndex < overlapSamples.U, fire)

        // -------------------------
        // Interpolation
        // -------------------------

        val interpolation = Module(new LinearInterpolationMul(inputDataWidth, samples, overlapSamples))

        interpolation.io.a := s1Tail
        interpolation.io.b := s1Sample
        interpolation.io.index := s1Index

        when(s1Blend) {
            outputSample := interpolation.io.out
        }

        // Tail management remains tied to IFFT transfers.

        when(io.start && !busy && firstFrame) {
            hasTail := false.B
        }

        when(fire) {
            when(outputIndex >= (samples - overlapSamples).U) {
                tail(overlapIndex) := pcmSample
            }

            when(outputIndex === lastIndex) {
                hasTail := true.B
            }
        }
    }

    // -------------------------
    // Pipeline stage 2: Result
    // -------------------------

    val s2Valid = RegNext(s1Valid, false.B)
    val s2Addr = RegEnable(s1Addr, s1Valid)
    val s2Sample = RegEnable(outputSample, s1Valid)

    // -------------------------
    // Output memory write
    // -------------------------

    when(s2Valid) {
        memOut.write(s2Addr, s2Sample)

        when(s2Addr === lastIndex) {
            outputComplete := true.B
        }
    }

    // Advance the input-side counter independently
    // of the output memory write.

    when(fire) {
        when(outputIndex =/= lastIndex) {
            outputIndex := outputIndex + 1.U
        }
    }

    // -------------------------
    // Output memory read
    // -------------------------

    val readEn = io.readEn && state === DONE
    val readData = memOut.read(io.readAddr, readEn)
    val readValid = RegNext(readEn, false.B)

    io.readData := 0.S(inputDataWidth.W)

    when(readValid) {
        io.readData := readData
    }

    // -------------------------
    // State machine
    // -------------------------

    switch(state) {
        is(IDLE) {
            when(io.start) {
                inputIndex := 0.U
                filterIndex := 0.U
                outputIndex := 0.U
                outputComplete := false.B
                state := READ
            }
        }

        is(READ) {
            // Wait for synchronous RAM read
            state := SEND
        }

        is(SEND) {
            when(fft.io.in.fire) {
                when(inputIndex === lastIndex) {
                    state := DRAIN
                }.otherwise {
                    inputIndex := inputIndex + 1.U
                    state := READ
                }
            }
        }

        is(DRAIN) {
            // Wait for all IFFT results
            when(outputComplete) {
                state := DONE
            }
        }

        is(DONE) {
            when(io.start) {
                inputIndex := 0.U
                filterIndex := 0.U
                outputIndex := 0.U
                outputComplete := false.B
                state := READ
            }
        }
    }
}
