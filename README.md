# FFT + signal processing + inverse-FFT
Repository for the DTU Agile Hardware Design course [Agile Hardware Design [02203]](https://lifelonglearning.dtu.dk/compute/enkeltfag/agil-hardwareudvikling/), containing the project files for group 10.

## Table of Contents

- [Introduction / Motivation](#introduction--motivation)
- [Features](#features)
- [System Overview](#system-overview)
- [Build and Run](#build-and-run)
- [Using the Board (AudioTop)](#using-the-board-audiotop)
- [Using the Board (UartTop)](#using-the-board-uarttop)
- [Project Structure](#project-structure)
- [Design and Implementation](#design-and-implementation)
- [Testing](#testing)
- [Results](#results)
- [Future Work](#future-work)

## AI Statement
AI was used to support research into the underlying mathematical concepts, assist in the development of Python-based co-simulation, and review written text for clarity, grammar, and consistency.

## Introduction / Motivation

We wanted to explore how digital signal processing could be implemented directly in hardware, from capturing an audio signal to transforming it into the frequency domain, filtering selected frequencies and reconstructing the processed signal for playback.

The project implements a parameterized radix-2 FFT and IFFT with a configurable transform length and input width. The number of stages is determined by the transform length as $\log_2(N)$. The integrated audio pipeline demonstrates frequency-domain filtering on short recordings using the microphone, switches and PWM audio interface of the Nexys A7-100T.

### Authors
- Marilouise Arbøl - (s214401)
- Sebastian Tobias Holdt - (s235475)
- Mads Pedersen - (s235472)
- Frederik Lauritz Udby - (s224781)
- Robert Yoo - (s253067)

## Features

The project's central feature is a parameterized, hardware-based audio pipeline that combines FFT analysis, frequency filtering and inverse transformation. The main features are:

- **Complete audio-processing chain:** Captures, processes and plays back audio directly in hardware.
- **Configurable FFT size and sample width:** The transform length and input width are configurable. AudioTop currently requires an 8-bit sample width.
- **Microphone input:** Converts a PDM microphone signal into PCM samples.
- **Forward FFT:** Converts real audio samples into complex frequency-domain data using a radix-2 FFT.
- **Frequency-domain filtering:** A 16-bit mask controls approximately logarithmically distributed frequency bands.
- **Inverse FFT:** Reconstructs time-domain samples from the filtered frequency-domain data.
- **Configurable frame overlap:** Overlapping IFFT frames are crossfaded using linear interpolation. Overlap can also be disabled.
- **Speaker output:** Outputs audio through a PWM interface.
- **Uart input and output:** Use UART instead of microphone/speaker to process external signals and to not limit processing to audio signals.
- **Non-destructive processing:** Original and processed recordings are stored separately.
- **Independent audio control:** Recording, processing and playback are requested separately and executed one operation at a time.
- **Pipelined butterfly computation:** The sequential FFT and IFFT support issuing one butterfly per clock cycle.
- **Banked memory architecture:** Two parity-based synchronous memory banks support in-place computation with simultaneous operand reads and result writes.
- **Hardware generation and testing:** The Chisel design generates Verilog and includes automated tests for individual modules and system integration.

### Current Limitations

- AudioTop currently requires 8-bit PCM, a 100 MHz system clock and a 12.5 kHz sample rate.
- The microphone uses rectangular averaging for decimation, which provides limited anti-aliasing attenuation.
- Integer coefficient quantization and truncation reduce reconstruction precision. IFFT output narrowing wraps on overflow rather than saturating.
- The current mirrored frequency-band mapping uses `N - 1 - k` instead of the conjugate partner `(N - k) % N` at band boundaries.
- Processing is block-based rather than continuous streaming. Frames are rectangular; crossfading does not implement a full windowed overlap-add filter.
- Some frequency bands contain no bins at small transform lengths.
- Full-size hardware audio quality is not established by the small-frame integration tests alone.

## System Overview

![AudioTop system overview showing capture, overlapping FFT processing, and playback](figures/system-overview.svg)

The system captures PCM samples into recording memory, processes overlapping or non-overlapping frames into a separate output memory, and plays the selected recording through the PWM audio interface.

## Build and Run

### Prerequisites

- **Java 17** and **sbt** to compile the Chisel design and generate Verilog.
- **GNU Make** to use the project build targets.
- **Python 3** with the packages in [`requirements.txt`](requirements.txt) for waveform generation and co-simulation.
- **Verilator** and a C++ compiler for tests that use native simulation. CI uses Verilator 5.044 and Clang.
- **AMD Vivado** on the command line and a **Nexys A7-100T** board for FPGA builds and programming. Vivado is not required for Scala compilation or Verilog generation.

Run the following commands from the repository root:

```bash
python3 -m pip install -r requirements.txt
```

### Compile and generate Verilog

Compile the Scala and Chisel sources:

```bash
sbt compile
```

Generate the microphone-to-speaker audio design:

```bash
make rtl
```

Generated files are written to `generated/`. The defaults are `TOP=AudioTop`,  1024 samples and an 8-bit sample width. Override them when generating the design, for example:

```bash
make rtl TOP=UartTop SAMPLES=64 WIDTH=8
```

`SAMPLES` must be a power of two and at least 2. [`AudioTop`](src/main/scala/top/AudioTop.scala) itself requires `WIDTH=8`, independently of the FPGA constraints.

If `OVERLAP_SAMPLES=SAMPLES/2` is specified, AudioTop will use 50% frame overlap.
Frames advance by `SAMPLES - OVERLAP_SAMPLES`; the blended head of each frame
replaces the preceding frame's tail. Partial final frames are zero-padded for
processing and trimmed when stored, preserving the recording length. Use the default
`OVERLAP_SAMPLES=0` to disable interpolation. Otherwise, overlap must be a power
of two from 2 through `SAMPLES/2`; use zero for a two-sample transform.
For example:

```bash
make rtl TOP=AudioTop SAMPLES=1024 OVERLAP_SAMPLES=512
make rtl TOP=AudioTop SAMPLES=1024 OVERLAP_SAMPLES=0
```

The default [`Makefile`](Makefile) top is [`AudioTop`](src/main/scala/top/AudioTop.scala). To use the UART instead of the microphone and the speaker, specify `TOP=UartTop`. This instantiates an [`FFTDsp`](src/main/scala/dsp/FFTDsp.scala) as its dsp core. This consists of the FFT/filter/IFFT pipeline. If only an FFT is wanted, specify `DSP=FFTOnly`. If no dsp core is wanted, specify `DSP=EmptyDsp`. In the last case, the output values will match the input values exactly. Examples of this are:

```bash
make rtl TOP=UartTop SAMPLES=1024 DSP=FFTDsp
make rtl TOP=UartTop SAMPLES=32 DSP=FFTOnly
```

### Configuration Parameters

| Parameter              | Default                                         | Requirements                                                                                                                                    |
| ---------------------- | ----------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| `SAMPLES`              | 1024                                            | Power of two, at least 2                                                                                                                        |
| `OVERLAP_SAMPLES`      | 0                                               | Zero or a power of two between 2 and `SAMPLES/2`                                                                                                |
| `WIDTH`                | 8                                               | AudioTop requires 8 bits                                                                                                                        |
| `SAMPLE_RATE`          | 12500                                           | Fixed for AudioTop                                                                                                                              |
| `CLK_FREQ`             | 100000000                                       | Fixed for AudioTop                                                                                                                              |
| `RECORDING_SAMPLES`    | Approximately one second                        | At least `SAMPLES` and divisible by `SAMPLES`                                                                                                   |
| `TOP`                  | [`AudioTop`](src/main/scala/top/AudioTop.scala) | Use [`UartTop`](src/main/scala/top/UartTop.scala) for UART instead of microphone/speaker                                                        |
| `DSP`                  | [`FFTDsp`](src/main/scala/dsp/FFTDsp.scala)     | Only applicable for `TOP=UartTop`. Alternatives: [`FFTOnly`](src/main/scala/dsp/FFTOnly.scala), [`EmptyDsp`](src/main/scala/dsp/EmptyDsp.scala) |

If `RECORDING_SAMPLES` is not specified, the recording length is calculated as

$$L=N\left\lceil\frac{f_s}{N}\right\rceil.$$

This rounds one second of audio up to a whole number of FFT frames. For example, at 12.5 kHz with `SAMPLES=1024`, the default is 13,312 samples (approximately 1.065 seconds).

### Build and program the FPGA

With Vivado available on `PATH`, generate the audio design and build a bitstream for the Nexys A7-100T:

```bash
make fpga TOP=AudioTop SAMPLES=1024
```

Or simply:

```
make
```

To include interpolation:

```bash
make fpga TOP=AudioTop SAMPLES=1024 OVERLAP_SAMPLES=512
```

The bitstream is written to `vivado/build/fft.bit`. Connect the board and program the already-built bitstream on Linux with:

```bash
make fpga-flash
```

This programming target uses Vivado’s hardware server. Ensure the board is connected and the server is available. See [Using the Board (AudioTop)](#using-the-board-audiotop) for the physical controls and filter switches.

### Run the tests and co-simulation

Generate the default sine input and run the test suite:

```bash
make sine PYTHON=python3
sbt test
```

To generate an FFT comparison plot using the default 32-sample input:

```bash
make image PYTHON=python3
```

The plot is saved as `co-simulation/fft_comparison.png`. The comparison test currently requires `SAMPLES=32`.

## Using the Board (AudioTop)

### Buttons and Filter Switches

The controller accepts three independent button requests:

| Logical input | Physical button | Function                       |
| ------------- | --------------- | ------------------------------ |
| `start`       | Up (BTNU)       | Capture a new recording        |
| `process`     | Left (BTNL)     | Process the original recording |
| `output`      | Right (BTNR)    | Play the current recording     |
| `reset`       | Center (BTNC)   | Reset the system               |

Switch `SW[i]` controls bit `i` of the frequency mask. A value of 1 passes the associated bins; a value of 0 suppresses them. Set all 16 switches high for all-pass processing, or all low to suppress every bin. The mask is latched when processing starts. The physical pin assignments are defined in [`Nexys-A7-100T-AudioTop.xdc`](vivado/constraints/AudioTop/Nexys-A7-100T-AudioTop.xdc).

### Status LEDs

| LED     | `streamOut` bit | Status                             |
| ------- | --------------: | ---------------------------------- |
| LD0     | 0               | A recording is available           |
| LD1     | 1               | A processed recording is available |
| LD2     | 2               | Speaker playback is active         |
| LD3–LD7 | 3–7             | Unused (off)                       |

Starting a new recording clears both the recording and processed-recording indicators. Starting a new processing pass clears only the processed-recording indicator until processing is complete.

### Capture, Process and Playback

1. Press **BTNU** to capture a recording and wait for LD0.
2. Set the desired frequency mask using the switches.
3. Press **BTNL** to process the recording and wait for LD1.
4. Press **BTNR** to play the processed audio. LD2 indicates active playback. Playback before processing uses the original recording.

Requests received while another operation is active are ignored rather than queued.

### Reprocessing an Existing Recording

Change the filter switches and request processing again. Each processing pass reads the original recording, writes into a separate processed memory and clears the retained interpolation history. It does not repeatedly filter the previous output.

## Using the Board (UartTop)

### With [`uart-audio-processor.py`](uart-audio-processor.py)

This usage requires the board to be synthesized with `TOP=UartTop`, `DSP=FFTDsp` and `SAMPLES=1024`. 

The utility python program [`uart-audio-processor.py`](uart-audio-processor.py) can be used to process external audio files stored on a PC by transmitting the audio to the board and receiving the processed audio. The usage of the program is:

| Argument         | Required | Description                                                                      |
| ---------------- | -------- | -------------------------------------------------------------------------------- |
| -i/-input        | Yes      | The path of the input .mp3 file to be processed                                  |
| -o/-output       | Yes      | The path of the output .mp3 file to store the processed data                     |
| -p/--serial-port | No       | The serial port to be used. If not provided, the program will find a serial port |

Example usage where `sample-input.mp3` is an existing .mp3 file:

```bash
python3 uart-audio-processor.py -i sample-input.mp3 -o sample-output.mp3
```

During processing, the board will use its switches to control the bands of the band pass filter as described in [Using the Board (AudioTop)](#using-the-board-audiotop). 

### With [`uart-communicator.py`](uart-communicator.py)

This usage requires the board to be synthesized with `TOP=UartTop` and any `DSP` and `SAMPLES` combination desired.

The utility python program [`uart-communicator.py`](uart-communicator.py) can be used to process raw data by transmitting it to the board and receiving processed data depending on `DSP` synthesized on the board. The intention of this utility program is to test the functionality of the different elements of the `DSP` on physical hardware. The usage of the program is:

| Argument         | Required | Description                                                                      |
| ---------------- | -------- | -------------------------------------------------------------------------------- |
| -i/-input        | Yes      | The path of the input .hex file                                                  |
| -o/-output       | No       | The path of the output .hex file                                                 |
| -x/-expected     | No       | The path of a .hex file containing expected values                               |
| -p/--serial-port | No       | The serial port to be used. If not provided, the program will find a serial port |

The number of samples in the input .hex file (and the .hex file with expected values if provided) must match `SAMPLES`. If no output or expected file is specified, the program will print the received values to the terminal in a human readable format. If an output file is specified, it will instead write the received values in the same .hex file format to this. If an expected file is specified, the program will assert that the received values and the expected values are identical and exit with a non-zero exit code if they are not. The -output and -expected options are mutually exclusive.

Example usage where `co-simulation/generated_hex/32/sine.hex` is a .hex file with 32 samples, and the board was synthesized with `SAMPLES=32`:

```bash
python3 uart-communicator.py -i co-simulation/generated_hex/32/sine.hex
python3 uart-communicator.py -i co-simulation/generated_hex/32/sine.hex -o co-simulation/generated_hex/32/sine_out.hex
```

## Project Structure

Generated output directories (`generated/`, `target/`, `test_run_dir/` and `vivado/build/`) are omitted below.

```text
Agile-FFT-Project/
├── .github/
│   ├── actions/                 # Shared Python and hardware setup actions
│   └── workflows/               # CI and regression workflows
├── src/
│   ├── main/
│   │   ├── resources/           # Verilog PDM microphone deserializer
│   │   └── scala/
│   │       ├── arithmetic/      # Fixed-point division and linear interpolation
│   │       ├── audioIO/         # Microphone, PCM conversion and PWM playback
│   │       ├── buffer/          # Frame loading and storage
│   │       ├── cosimulation/    # Scala software FFT reference models
│   │       ├── dsp/             # FFT/filter/IFFT pipeline and DSP interfaces
│   │       ├── fft/             # Sequential and combinational FFT/IFFT, and DFT
│   │       ├── filter/          # Frequency-bin masking
│   │       ├── interfaces/      # Complex samples and streaming interfaces
│   │       ├── timing/          # Sample-rate tick generation
│   │       └── top/             # Audio and UART top-level modules
│   └── test/scala/
│       ├── arithmetic/          # Arithmetic tests
│       ├── audioIO/             # Capture and playback tests
│       ├── buffer/              # Frame-transfer tests
│       ├── cosimulation/        # Reference-model and generated-data checks
│       ├── dsp/                 # DSP pipeline tests
│       ├── fft/                 # Transform and streaming tests
│       ├── filter/              # Frequency-mask tests
│       ├── timing/              # Sample-rate timing tests
│       ├── top/                 # Top-level integration and configuration tests
│       └── util/                # Shared test helpers and reference utilities
├── figures/                     # System overview SVG and editable draw.io diagram
├── co-simulation/               # Python signal generation, FFT comparison and plots
├── vivado/
│   ├── constraints/             # Nexys A7 pin and timing constraints
│   ├── scripts/                 # Build, simulation, reporting and programming Tcl
│   ├── config.mk                # FPGA build configuration
│   └── Makefile                 # Vivado flow targets
├── Sprints/                     # Sprint plans and meeting notes
├── lab4/                        # Separate lab build configuration
├── project/build.properties     # sbt version
├── build.sbt                    # Scala, Chisel and test dependencies
├── Makefile                     # RTL generation, simulation and FPGA targets
├── requirements.txt             # Python dependencies
├── uart-audio-processor.py      # UART audio processing utility
├── uart-communicator.py         # UART communication utility
└── README.md
```

## Design and Implementation

### Audio Capture and Input Buffer

The microphone continuously generates PCM samples. [`AudioTop`](src/main/scala/top/AudioTop.scala) stores samples only in its `Capture` state and advances the recording address when the microphone asserts its write-enable signal. Capture ends after `recordingSamples` valid samples have been stored.

### PDM-to-PCM Conversion

The onboard microphone represents sound using **Pulse Density Modulation (PDM)**, a stream of single bits in which the density of ones reflects the signal amplitude. The FFT operates on numerical samples, so the microphone data is converted to **Pulse Code Modulation (PCM)**.

The [`Microphone`](src/main/scala/audioIO/Microphone.scala) module connects two stages. The Verilog [`PdmDes`](src/main/resources/PdmDes.v) module generates the microphone clock, samples the incoming stream and collects it into 16-bit words. A register boundary transfers each word and its valid signal to the Chisel [`PCM`](src/main/scala/audioIO/PCM.scala) module.

[`PCM`](src/main/scala/audioIO/PCM.scala) counts the ones in ten consecutive valid words, giving a count $c$ for every 160 PDM bits. It subtracts the midpoint of 80 and scales the result into a signed 8-bit sample:

$$x_{\mathrm{PCM}}=\operatorname{trunc}\left(\frac{127(c-80)}{80}\right).$$

The default 160-bit configuration implements the scaling with a precomputed lookup table. Equal numbers of ones and zeros represent zero amplitude; the output ranges from -127 to +127.

This reduction from 160 PDM bits to one PCM sample is called *decimation*. At a 100 MHz system clock, the fixed microphone divider produces a 2 MHz PDM clock and a PCM sample rate of 12.5 kHz. The rectangular averaging filter provides limited anti-aliasing attenuation.

### Recording Memory and Frame Transfers

#### Original and Processed Recording Memories

[`AudioTop`](src/main/scala/top/AudioTop.scala) contains two independent synchronous memories, `recordingMem` and `processedMem`, each holding `recordingSamples` signed 8-bit values. Both are annotated for block RAM inference and use one read and one write port. Only capture writes the original recording. All processing results are written to the processed memory.

#### Frame Loading and Storage

[`FrameLoader`](src/main/scala/buffer/FrameLoader.scala) reads samples at `frameStart + index` from the original recording and writes them at local address `index` in the DSP input buffer. [`FrameStore`](src/main/scala/buffer/FrameStore.scala) performs the reverse transfer from the DSP output buffer into the processed recording. Both align addresses and enables with the one-cycle synchronous read latency and drain the final response before asserting completion. The loader pads out-of-range samples with zero; the store trims writes at the original recording boundary.

### FFT

#### Sequential Radix-2 Architecture

The sequential FFT ([`FFTSeq`](src/main/scala/fft/FFTSeq.scala)) and IFFT ([`IFFTSeq`](src/main/scala/fft/IFFTSeq.scala)) share a common radix-2 implementation, [`Radix2Seq`](src/main/scala/fft/Radix2Seq.scala), configured at elaboration for either the forward or inverse transform. Input samples are stored in bit-reversed order, allowing the transformed samples to be returned in natural order.

The transform executes $\log_2(N)$ stages, each consisting of $N/2$ butterfly operations. Intermediate results are stored in synchronous memory and updated in place, avoiding a separate buffer for every stage.

The transform uses a ready/valid streaming interface. It accepts a complete frame before computation begins and holds output samples stable when the receiver applies backpressure. Forward and inverse transforms use separate instances of the shared core in [`FFTDsp`](src/main/scala/dsp/FFTDsp.scala).

#### Butterfly Operations

The butterfly is the basic calculation used in the radix-2 FFT and IFFT. For complex inputs $A$ and $B$, it multiplies $B$ by a complex twiddle factor $W$ and then adds and subtracts the result:

$$T=WB,\qquad Y_0=A+T,\qquad Y_1=A-T.$$

For a stage with butterfly group size $m$ and position $j$ within the first half of that group, the angle is $\theta=2\pi j/m$. The forward FFT uses $W=\cos(\theta)-i\sin(\theta)$, while the inverse FFT uses $W=\cos(\theta)+i\sin(\theta)$. Inverse butterfly results are additionally normalized by two.

#### Butterfly Pipelining

The butterfly computation is divided into pipeline stages to reduce the combinational critical path and increase throughput.

| Stage | Operation                                            |
| ----- | ---------------------------------------------------- |
| E0    | Synchronous memory read, routing and twiddle capture |
| E1    | Multiplication of twiddle factors and operands       |
| E2    | Combination of complex multiplication products       |
| E3    | Fixed-point rescaling                                |
| E4    | Registration of corrected division results           |
| E5    | Butterfly addition, subtraction and memory writeback |

The pipeline can issue one butterfly per clock cycle. Each FFT stage waits for the remaining pipeline operations to complete before advancing to the next stage.

#### Parity-Based Memory Banking

The intermediate FFT results are distributed across two synchronous memory banks, each containing $N/2$ complex samples.

The memory bank is selected using the XOR reduction of the logical address bits. Since the two operands of a radix-2 butterfly differ by exactly one address bit, their address parities are always different.

The row index is obtained by dropping the least significant address bit. Each bank has one read accessor and one write accessor for a whole complex sample, allowing two complex values to be read and two results to be written per clock cycle. Assertions check that concurrent reads and writes do not collide at the same row.

### Fixed-Point Arithmetic

#### Sample Widths and Bit Growth

For an input width $w$ and a transform length $N$, each real and imaginary component of the working buffer has width $w+\log_2(N)$. Forward stages increase the effective signed width by one bit per stage; inverse stages normalize by two instead. For example, a 1024-point transform with 8-bit input uses 18-bit working components. These additional bits accommodate integer growth rather than fractional precision.

#### Twiddle Factors and Division by 127

Twiddle factors are complex roots of unity. Their real and imaginary components are precomputed at elaboration and represented as signed integers scaled by 127:

$$W_{\mathrm{int}}=\operatorname{round}(127W).$$

Each component is rounded using `Math.round` and lies between -127 and +127. After complex multiplication, [`Div127`](src/main/scala/arithmetic/Div127.scala) rescales the products by dividing by 127. The signed division truncates toward zero.

#### Rounding, Truncation and Overflow

| Operation                      | Numerical behavior                            |
| ------------------------------ | --------------------------------------------- |
| Twiddle coefficient generation | Rounded to nearest integer using `Math.round` |
| Division by 127                | Truncation toward zero                        |
| IFFT normalization by two      | Truncation toward zero                        |
| Interpolation right shift      | Rounding toward negative infinity             |
| IFFT output narrowing          | Retains the low output-width bits; wraps on overflow |

These operations approximate the mathematical transform. Quantization errors are particularly relevant for quiet audio, and output overflow may introduce audible distortion.

### Frequency-Domain Filter

[`BandpassFilter`](src/main/scala/filter/BandpassFilter.scala) implements a multiband binary frequency mask rather than a conventional single bandpass filter. It assigns bins to approximately logarithmically distributed bands using an elaboration-time lookup table.

#### Frequency Resolution and Band Mapping

The frequency resolution depends on the transform length $N$ and the sampling frequency $f_s$:

$$\Delta f=\frac{f_s}{N}$$

For a sampling frequency of 12.5 kHz, the Nyquist frequency is 6.25 kHz.

| FFT size | Frequency resolution |
| -------- | -------------------- |
| 32       | 390.63 Hz            |
| 128      | 97.66 Hz             |
| 512      | 24.41 Hz             |
| 1024     | 12.21 Hz             |

The frequency bands are approximately logarithmically distributed, providing finer frequency control at lower frequencies and wider bands at higher frequencies.

For smaller transform lengths, some frequency bands may contain no frequency bins due to the limited frequency resolution. Increasing the transform length provides finer frequency selection.

For a 1024-point transform, the following table is derived from the current elaboration-time lookup table. The ranges show discrete non-negative bin centers, not ideal continuous filter cutoff frequencies.

| Switch | Non-negative FFT bins | Bin-center frequency range (Hz) |
| ------ | --------------------- | ------------------------------: |
| SW0    | 0                     | 0.00                            |
| SW1    | 1                     | 12.21                           |
| SW2    | 2                     | 24.41                           |
| SW3    | 3                     | 36.62                           |
| SW4    | 4–6                   | 48.83–73.24                     |
| SW5    | 7–9                   | 85.45–109.86                    |
| SW6    | 10–14                 | 122.07–170.90                   |
| SW7    | 15–21                 | 183.11–256.35                   |
| SW8    | 22–32                 | 268.55–390.62                   |
| SW9    | 33–48                 | 402.83–585.94                   |
| SW10   | 49–71                 | 598.14–866.70                   |
| SW11   | 72–106                | 878.91–1293.95                  |
| SW12   | 107–157               | 1306.15–1916.50                 |
| SW13   | 158–233               | 1928.71–2844.24                 |
| SW14   | 234–345               | 2856.45–4211.43                 |
| SW15   | 346–512               | 4223.63–6250.00                 |

The table describes non-negative frequencies only; the current negative-frequency mapping has the asymmetry described below.

#### Frequency Masking

A mask bit selects whether both the real and imaginary components of a bin pass through unchanged or are replaced by zero. [`FFTDsp`](src/main/scala/dsp/FFTDsp.scala) advances the filter index only when a frequency sample is transferred to the IFFT.

#### Current Mapping Limitations

The current implementation mirrors the first half of the band-index table to the second half. This pairs bin $k$ with $N-1-k$ rather than its conjugate partner $(N-k)\bmod N$. Consequently, bins at some band boundaries may be filtered asymmetrically. This limitation should be corrected in both the hardware and reference model; an all-pass mask is unaffected by the mapping error.

### Inverse FFT

The **Inverse Fast Fourier Transform (IFFT)** reconstructs a sequence of time-domain samples from the filtered frequency components.

[`IFFTSeq`](src/main/scala/fft/IFFTSeq.scala) receives one complex frequency-domain sample at a time through a ready/valid interface and collects a complete frame before performing the inverse transform. It uses the same sequential radix-2 architecture as the forward FFT, but reverses the sign of the imaginary twiddle component and divides the butterfly results by two at each stage.

For a transform of $N$ samples, there are $\log_2(N)$ stages, giving an overall normalization factor of $1/N$. Since division is performed on signed integers, truncation at each stage means the result is an approximation of the mathematical inverse FFT.

The reconstructed samples are returned in natural time order. The real component is used for audio playback. Coefficient quantization and truncation introduce differences from the original audio, and narrowing the output to eight bits can cause wrapping on overflow.

### Frame Overlap and Linear Interpolation

#### Overlapping Frames and Crossfading

For frame length $N$ and overlap $O$, the hop size is $H=N-O$. Consecutive frames start at offsets $0,H,2H,\ldots$ in the original recording. [`FFTDsp`](src/main/scala/dsp/FFTDsp.scala) retains the previous processed frame's last $O$ samples and blends them with the next frame's first $O$ samples.

For overlap index $i$, previous tail sample $a_i$ and current head sample $b_i$, the crossfade is

$$y_i=a_i+\left\lfloor\frac{i(b_i-a_i)}{O}\right\rfloor,\qquad 0\le i<O.$$

The interpolation uses complementary weights $(1-i/O)$ and $i/O$, preserving the sample value when both overlapping samples are equal.

#### Hardware Implementation and Pipelining

Because $O$ is a power of two, division is implemented by an arithmetic right shift. [`FFTDsp`](src/main/scala/dsp/FFTDsp.scala) instantiates [`LinearInterpolationMul`](src/main/scala/arithmetic/LinearInterpolationMul.scala), which allows Vivado to map the multiplication to dedicated DSP resources. A balanced shift-and-add alternative also exists in [`LinearInterpolation`](src/main/scala/arithmetic/LinearInterpolation.scala).

Two register boundaries surround the interpolation in [`FFTDsp`](src/main/scala/dsp/FFTDsp.scala). Addresses, valid bits and sample data advance together, preserving a throughput of one IFFT output sample per clock cycle while adding two cycles before the output memory write. Completion is asserted only when the final pipelined write commits.

#### Interpolation History and Reprocessing

With overlap enabled, the first frame of every processing pass asserts `firstFrame`, clearing the retained-tail validity. Subsequent frames use the previous frame's unblended tail. With `OVERLAP_SAMPLES=0`, the Scala elaboration conditional excludes the interpolation module and tail buffer entirely; the two output pipeline stages remain.

#### First and Final Frame Handling

The first frame is stored without blending. Each later blended head overwrites the preceding frame's tail at the same global recording addresses. The number of frames for recording length $L$ is

$$F=1+\left\lceil\frac{L-N}{H}\right\rceil.$$

If the last frame extends beyond the recording, its missing inputs are zero-padded and out-of-range output writes are omitted. The final recording length therefore remains $L$ samples. With zero overlap or 50% overlap and the current frame-aligned recording length, the final frame fits exactly.

### Output Buffer and Speaker Interface

[`Speaker`](src/main/scala/audioIO/Speaker.scala) reads samples sequentially from the selected recording memory. It prefetches synchronous RAM responses and holds each sample for an exact sample period generated by [`SampleRateTick`](src/main/scala/timing/SampleRateTick.scala). At 100 MHz and 12.5 kHz, one audio sample occupies 8,000 system-clock cycles.

Signed PCM is converted to unsigned PWM input by flipping the sign bit. [`PWMSpeaker`](src/main/scala/audioIO/PWMSpeaker.scala) uses a free-running 8-bit counter to produce an active-low PWM waveform, with an enabled audio output. At 100 MHz, the PWM carrier frequency is 390.625 kHz. The playback sample returns to the unsigned midpoint when playback finishes.

### Top-Level Audio Controller

#### State Machine and Frame Scheduling

[`AudioTop`](src/main/scala/top/AudioTop.scala) coordinates acquisition, frame transfer, DSP processing and playback using a state machine. Processing follows `LoadFrame -> Launch -> WaitForDsp -> StoreFrame`, repeating until the final frame has been stored. Capture, processing and playback are mutually exclusive.

#### Button Synchronization and Request Priority

Each of the three operation buttons passes through two synchronization registers followed by rising-edge detection. The center button is the active-high system reset. Requests are accepted only in `Idle`. Simultaneous requests have priority capture, processing, then playback. Requests made during an active operation are not queued. The implementation does not include a dedicated mechanical debounce filter.

#### Filter Mask Latching

The mask is captured when a processing request is accepted and remains constant for every frame in that pass. Switch changes during processing therefore do not modify the recording currently being processed.

RTL assertions check recording memory bounds, exclusive memory access, preservation of the original recording and correct coordination of the frame transfer and DSP modules.

## Testing

The project uses **ScalaTest** and **ChiselTest** to simulate hardware modules and check their outputs against expected values. The tests cover individual components, the FFT processing chain, and the top-level audio controller. Some tests use Verilator to simulate the Verilog microphone and integrated hardware.

### FFT and Inverse FFT
#### Sequential Transforms
[`Radix2SeqTest`](src/test/scala/fft/Radix2SeqTest.scala) checks both the sequential FFT and the inverse FFT with *2, 4, 32, 64,* and *128* samples. Each output's real and imaginary components are compared exactly with a fixed-point Scala software reference model that reproduces the hardware's arithmetic and width handling.

The inputs include zeroes, constant values, positive and negative impulses, alternating values, sine and cosine waves, combined frequencies, and reproducible random data. Multiple frames are processed in sequence to check that the transform returns its input-loading state correctly.

The tests also introduce pauses on the streaming interface. They check that the output remains valid and unchanged while the receiver is not ready, and that input is not accepted while the transform is computing or outputting a frame. For frames without pauses, the expected cycle count is checked.

[`IFFTSeqTest`](src/test/scala/fft/IFFTSeqTest.scala) also compares the inverse transform against the software reference for complex inputs. A separate round-trip test sends a 32-sample frame through the FFT and IFFT and checks that the reconstructed real samples are within 2 units of the input and the imaginary components are within 2 units of zero.

#### Combinational Transforms
[`FFTHardwareTest`](src/test/scala/fft/FFTHardwareTest.scala) checks the combinational FFT using several signals with recognizable frequency-domain results:
- A constant input produces a nonzero DC bin and zero in the other bins.
- An impulse produces an approximately flat spectrum.
- A single-frequency sine wave produces its largest peaks at the expected frequency bin and its mirror.
- Random inputs are compared with the integer software reference, allowing a difference of up to 2 units per real or imaginary component.

The combinational inverse FFT is also checked with a DC input and random complex frequency values.

#### Transform Memory and Arithmetic

[`Radix2SeqTest`](src/test/scala/fft/Radix2SeqTest.scala) checks the two half-depth memory banks, their read/write port counts, and conflict-free parity mapping across FFT stages. [`Div127Test`](src/test/scala/arithmetic/Div127Test.scala) checks signed division. [`LinearInterpolationTest`](src/test/scala/arithmetic/LinearInterpolationTest.scala) and [`LinearInterpolationMulTest`](src/test/scala/arithmetic/LinearInterpolationMulTest.scala) exercise boundary and random inputs for transform lengths from 32 to 1024 against an integer reference using floor division.

### DSP Pipeline and Interpolation Tests

[`FFTDspTest`](src/test/scala/dsp/FFTDspTest.scala) verifies FFT, masking and IFFT against a software reference using 32-sample frames. It also checks overlapping frames, retained-tail interpolation and history reset with several frequency masks. The reference currently reproduces the hardware frequency mapping; agreement alone does not establish mathematically correct conjugate symmetry.

### Frequency-Domain Filter Tests

[`SimpleBandpassTest`](src/test/scala/filter/SimpleBandpassTest.scala) verifies frequency-bin masking using an all-pass mask, an all-stop mask, individual enabled bands and a random mask.

Both the real and imaginary components are compared against the expected output. The reference model currently reproduces the hardware's frequency mapping, so independent conjugate-symmetry tests are required to verify its mathematical correctness.

### Recording Buffer and Frame-Transfer Tests

[`FrameTransferTest`](src/test/scala/buffer/FrameTransferTest.scala) checks repeated synchronous frame loading and storage at different start addresses, including overlapping and partial frames. It verifies the expected data and addresses, zero padding and trimming.

### Microphone and PCM Conversion Tests

[`PCMTest`](src/test/scala/audioIO/PCMTest.scala) checks density-to-PCM conversion, invalid-word handling and reproducible random PDM inputs. [`PdmBlackBoxTest`](src/test/scala/audioIO/PdmBlackBoxTest.scala) and [`MicrophoneTest`](src/test/scala/audioIO/MicrophoneTest.scala) exercise the deserializer and microphone acquisition, including enable behavior and valid samples.

### Speaker Playback and Sample-Timing Tests

[`PlaybackTest`](src/test/scala/audioIO/PlaybackTest.scala) checks sample order, exact sample duration and repeated playback. [`SpeakerTest`](src/test/scala/audioIO/SpeakerTest.scala) verifies that PWM duty cycle varies with the sample value and that the audio output is enabled. [`SampleRateTickTest`](src/test/scala/timing/SampleRateTickTest.scala) checks sample tick timing.

### Top-Level Integration and Configuration Tests

[`AudioTopTest`](src/test/scala/top/AudioTopTest.scala) verifies separate recording memories, capture, frame transfers, non-destructive processing, reprocessing and playback against a reference model. Its functional configurations use eight-point transforms, 24-sample recordings and overlaps of 0, 2 and 4 samples. [`AudioConfigurationTest`](src/test/scala/top/AudioConfigurationTest.scala) verifies rejection of unsupported configurations. [`UartTopTest`](src/test/scala/top/UartTopTest.scala) tests the UART path with [`EmptyDsp`](src/main/scala/dsp/EmptyDsp.scala).

### Co-Simulation and Reference Models

The repository includes floating-point ([`FFTFP`](src/main/scala/cosimulation/FFTFP.scala)) and fixed-point ([`FFTRadix2`](src/main/scala/cosimulation/FFTRadix2.scala)) software FFT models, generated waveform inputs and comparison tests. Exact comparison is used where the reference matches RTL arithmetic and width semantics, while tolerance-based comparisons are used to evaluate deviations from the mathematical transform or original input signal.

The `generate-hex` target generates input waveforms using [`generate_hex.py`](co-simulation/generate_hex.py) and corresponding reference HEX files using
[`GenerateHexReference.scala`](src/main/scala/cosimulation/GenerateHexReference.scala). The expected outputs are calculated using the existing fixed-point Scala FFT and IFFT software models, including frequency masking and output-width handling, without executing the Chisel hardware.

```bash
make generate-hex-all SAMPLES=1024
```

The generated reference files can be supplied to [`uart-communicator.py`](uart-communicator.py) using the `-x` argument, enabling bit-exact verification of the physical FPGA against the software reference when the configurations match. For example:

```bash
python3 uart-communicator.py -i co-simulation/generated_hex/1024/sine.hex -x co-simulation/generated_hex/1024/reference/bands16_maskffff_conjugate_saturate/sine.hex
```

To quickly test all HEX file test vectors on the physical FPGA run:

```bash
make test-generated-hex-board
```

A passing fixed-point reference comparison verifies numerical agreement with the hardware model but does not, by itself, establish perceptual audio quality. Full-size reconstruction tests and captured-audio comparisons remain useful additions.

### Continuous Integration

[Shared CI actions](.github/actions)

[GitHub Actions](.github/workflows) runs the full Scala and Chisel test suite on pushes to `main`,
pull requests targeting `main`, and manual workflow runs. The shared CI workflow
sets up Python 3.12, Java 17, sbt, and Verilator 5.044 with Clang on Ubuntu 24.04,
then generates the sine-wave test input with `make sine` and runs `sbt test`.
Dependency and tool caches reduce setup time, and outdated pull-request runs are
cancelled automatically.

## Results

### FPGA Resource Utilization

The following post-route resource utilization is from the [`AudioTop`](src/main/scala/top/AudioTop.scala) Vivado 2026.1 report for the Nexys A7-100T (`xc7a100tcsg324-1`) using 
```bash
make fpga TOP=AudioTop SAMPLES=1024 OVERLAP_SAMPLES=512 WIDTH=8 SAMPLE_RATE=12500 RECORDING_SAMPLES=13312
```

| Resource | Used | Available | Utilization |
| --- | ---: | ---: | ---: |
| LUTs | 4,235 | 63,400 | 6.68% |
| Flip-flops | 5,344 | 126,800 | 4.21% |
| Block RAM tiles | 13.5 | 135 | 10.00% |
| DSP blocks | 9 | 240 | 3.75% |
| Slices | 2,073 | 15,850 | 13.08% |

The implementation occupies a relatively small fraction of the FPGA resources. The report contains eight RAMB36E1 and eleven RAMB18E1 primitives, corresponding to 13.5 block RAM tiles. Further scaling or parallelization would also require verification of timing and memory bandwidth.

The transform size, overlap and recording length are not recorded in the utilization report itself. These generation parameters should be recorded alongside the report before comparing utilization across configurations.

### Timing and Processing Latency

The butterfly pipeline has a writeback latency of five clock cycles and an initiation interval of one clock cycle within each FFT stage.

The unstalled sequential-transform latency expected by [`SeqTransformTestUtils`](src/test/scala/util/SeqTransformTestUtils.scala) is

$$C(N)=2N+\log_2(N)\left(\frac{N}{2}+5\right).$$

This includes input loading, butterfly execution and output streaming for a single transform.

| FFT size | Expected transform cycles | Time at 100 MHz |
| ---: | ---: | ---: |
| 32 | 169 | 1.69 µs |
| 64 | 350 | 3.50 µs |
| 128 | 739 | 7.39 µs |
| 256 | 1576 | 15.76 µs |
| 512 | 3373 | 33.73 µs |
| 1024 | 7218 | 72.18 µs |

End-to-end processing also includes frame loading, both transforms, the frequency mask, output pipelining and frame storage. The single-transform latency must therefore not be interpreted as the complete audio-processing time.

For the 1024-point audio design with 512-sample overlap, using multiplication-based interpolation and a 100 MHz target clock, the reported final worst setup slack is approximately **+0.440 ns**. This indicates positive setup slack for the reported build. The corresponding routed timing summary, including hold timing and constraint coverage, should be retained with the resource report. End-to-end processing latency remains to be measured.

### Signal and Spectrum Comparisons

The FFT comparison plot can be generated using `make image`. Full-size audio quality can be evaluated by comparing the captured recording with the all-pass reconstruction, then applying selective masks and comparing the resulting spectra.

To assess the effect of frame overlap, compare reconstruction error (for example, mean absolute error in PCM units), discontinuities near frame boundaries and playback quality with overlap disabled and enabled. Quantitative full-size reconstruction results and listening-test observations remain to be documented.

## Future Work
- Improve PDM-to-PCM conversion by replacing the current boxcar decimation filter with better filter to improve high-frequency noise attenuation and reduce aliasing.
- Investigate properly normalized windowed overlap-add processing to reduce frame-boundary artifacts.
- Add full-size audio reconstruction tests in simulation and compare original and processed recordings.
- Explore benefits/demerits of parallel butterfly processing and continuous streaming audio.
