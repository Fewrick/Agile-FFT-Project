package cosimulation

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import scala.jdk.CollectionConverters._

/** Export a single-frame DSP reference using the existing software FFT/IFFT.
  * No hardware elaboration, simulation or separate FFT implementation is needed.
  * Input files contain one signed 8-bit two's-complement HEX byte per line.
  */
object GenerateHexReference {
  private def readHex(path: Path): Seq[Int] = {
    val values = Files.readAllLines(path, StandardCharsets.US_ASCII).asScala
      .zipWithIndex.map { case (line, index) =>
        val hex = line.trim
        require(hex.matches("[0-9a-fA-F]{2}"), s"$path:${index + 1}: expected one HEX byte")
        Integer.parseInt(hex, 16).toByte.toInt
      }.toVector
    require(values.length >= 2 && (values.length & (values.length - 1)) == 0,
      s"$path: FFT size must be a power of two, at least 2")
    values
  }

  // Same logarithmic band assignment as BandpassFilter; select the RTL's
  // conjugate (N-k) or original (N-1-k) mapping explicitly.
  private def maskIndices(samples: Int, bands: Int, mapping: String): Seq[Int] = {
    val d = math.log(samples / 2) / math.log(2) / bands
    val cutoffs = (0 until bands).map(i => math.pow(2.0, i * d))
    (0 until samples).map { k =>
      val bin = if (mapping == "conjugate") math.min(k, samples - k)
                else math.min(k, samples - 1 - k)
      (0 until bands - 1).find(i =>
        bin + 1 >= cutoffs(i) && bin + 1 < cutoffs(i + 1)
      ).getOrElse(bands - 1)
    }
  }

  def referenceDSP(input: Seq[Int], mask: BigInt, bands: Int,
                   mapping: String, overflow: String): Seq[Int] = {
    require(input.length >= 2 && (input.length & (input.length - 1)) == 0)
    require(input.forall(v => v >= -128 && v <= 127))
    require(bands >= 2 && mask >= 0 && mask.bitLength <= bands)
    require(Set("conjugate", "legacy").contains(mapping))
    require(Set("saturate", "wrap").contains(overflow))
    val spectrum = FFTRadix2.fft(input)
    val filtered = spectrum.zip(maskIndices(input.length, bands, mapping)).map {
      case (bin, index) => if (mask.testBit(index)) bin else ComplexValue(0, 0)
    }
    FFTRadix2.ifft(filtered).map { value =>
      if (overflow == "saturate") math.max(-128, math.min(127, value))
      else value.toByte.toInt
    }
  }

  def main(args: Array[String]): Unit = {
    require(args.length == 5,
      "Usage: GenerateHexReference <input-manifest> <hex-mask> <bands> <mapping> <overflow>")
    val mask = BigInt(args(1), 16)
    val bands = args(2).toInt
    val mapping = args(3)
    val overflow = args(4)
    require(bands >= 2 && mask >= 0 && mask.bitLength <= bands)
    require(Set("conjugate", "legacy").contains(mapping))
    require(Set("saturate", "wrap").contains(overflow))
    val maskHex = mask.toString(16)
    val paddedMask = "0" * math.max(0, (bands + 3) / 4 - maskHex.length) + maskHex
    val subdir = s"bands${bands}_mask${paddedMask}_${mapping}_${overflow}"
    val paths = Files.readAllLines(Paths.get(args(0)), StandardCharsets.UTF_8).asScala
    require(paths.nonEmpty, "Input manifest is empty")
    paths.foreach { name =>
      val path = Paths.get(name).toAbsolutePath.normalize()
      val result = referenceDSP(readHex(path), mask, bands, mapping, overflow)
      val output = path.getParent.resolve("reference").resolve(subdir).resolve(path.getFileName)
      Files.createDirectories(output.getParent)
      val encoded = result.map(value => f"${value & 0xff}%02X").mkString("\n") + "\n"
      Files.write(output, encoded.getBytes(StandardCharsets.US_ASCII))
      println(s"Generated reference: $output")
    }
  }
}
