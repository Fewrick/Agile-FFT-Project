package top

import chisel3._
import chisel3.util._
import chisel.lib.uart._
import dsp.{FFTDsp, FFTOnly, EmptyDsp}

class UartTop(val freq : Int, val baud : Int, val samples : Int, val width: Int, val bands: Int, val dsp: String = "EmptyDsp") extends Module {
  val io = IO(new Bundle {
    val rx = Input(Bool())
    val tx = Output(Bool())
    val mask = Input(UInt(bands.W))
  })

  require(samples >= 2 && isPow2(samples))
  require(width == 8, "UART supports eight-bit samples only")
  require(dsp == "FFTDsp" || dsp == "FFTOnly" || dsp == "EmptyDsp", "dsp must be one of: FFTDsp, FFTOnly, EmptyDsp")

  // Debug print for the parameters
  println(s"UartTop: freq = $freq, baud = $baud, samples = $samples, width = $width, bands = $bands, dsp = $dsp")

  val tx = Module(new Tx(freq, baud))
  io.tx := tx.io.txd
  tx.io.channel.bits := DontCare
  tx.io.channel.valid := false.B

  val rx = Module(new Rx(freq, baud))
  rx.io.rxd := io.rx
  rx.io.channel.ready := false.B

  val dspTop = dsp match {
    case "FFTDsp" => Module(new FFTDsp(width, samples, bands))
    case "FFTOnly" => Module(new FFTOnly(width, samples))
    case _ => Module(new EmptyDsp(width, samples))
  }
  dspTop.io.writeData := DontCare
  dspTop.io.writeAddr := DontCare
  dspTop.io.writeEn := false.B
  dspTop.io.start := false.B
  dspTop.io.readAddr := DontCare
  dspTop.io.readEn := false.B
  dspTop.io.mask := io.mask
  dspTop.io.firstFrame := false.B

  object State extends ChiselEnum {
    val write, launch, run, readRequest, read = Value
  }

  val state = RegInit(State.write)
  val sample = RegInit(0.U(log2Up(samples).W))

  switch (state) {
    is (State.write) {
      rx.io.channel.ready := true.B
      when (rx.io.channel.valid) {
        dspTop.io.writeData := rx.io.channel.bits.asSInt
        dspTop.io.writeAddr := sample
        dspTop.io.writeEn := true.B
        sample := sample + 1.U
        when (sample === (samples - 1).U) {
          sample := 0.U
          state := State.launch
        }
      }
    }

    is(State.launch) {
      dspTop.io.start := true.B
      state := State.run
    }

    is(State.run) {
      when(dspTop.io.done) {
        state := State.readRequest
      }
    }

    is(State.readRequest) {
      dspTop.io.readEn := true.B
      dspTop.io.readAddr := sample
      state := State.read
    }

    is(State.read) {
      dspTop.io.readEn := true.B
      dspTop.io.readAddr := sample

      tx.io.channel.bits := dspTop.io.readData.asUInt
      tx.io.channel.valid := true.B

      when(tx.io.channel.fire) {
        when(sample === (samples - 1).U) {
          sample := 0.U
          state := State.write
        }.otherwise {
          sample := sample + 1.U
          state := State.readRequest
        }
      }
    }
  }
}

object UartTop extends App {
  val samples = sys.props.get("samples").map(_.toInt).getOrElse(1024)
  val width = sys.props.get("width").map(_.toInt).getOrElse(8)
  val clkFreq = sys.props.get("clkFreq").map(_.toInt).getOrElse(100000000)
  val baud = sys.props.get("baud").map(_.toInt).getOrElse(1000000)
  val bands = sys.props.get("bands").map(_.toInt).getOrElse(16)
  val dsp = sys.props.get("dsp").getOrElse("FFTDsp")
  emitVerilog(new UartTop(clkFreq, baud, samples, width, bands, dsp), Array("--target-dir", "generated"))
}
