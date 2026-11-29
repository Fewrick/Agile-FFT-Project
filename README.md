# FFT + signal processing + inverse-FFT  
Repository for the DTU Agile Hardware Design course [Agile Hardware Design [02203]](https://lifelonglearning.dtu.dk/compute/enkeltfag/agil-hardwareudvikling/), containing the project files for group 10. 

## Table of Contents

- [Introduction / Motivation](#introduction--motivation)
- [Features](#features)
- [System Overview](#system-overview)
- [Build and Run (Prone to change)](#build-and-run-prone-to-change)
- [Using the Board](#using-the-board)
- [Project Structure](#project-structure)
- [Design and implementation](#design-and-implementation)
- [Testing](#testing)
- [Results](#results)
- [Future Work](#future-work)

## Introduction / Motivation 
We wanted to explore how digital signal processing could be implemented directly in hardware. We were interested in how an FFT algorithm works, because it gives an interesting way to break sound into frequency components.  We wanted to work with the whole process of using an FFT to  break down an audio clip, filtering specific selected frequencies, and applying an inverse FFT to reconstruct the clip. Thus learning how signal and music processing works when implemented in hardware. 

The idea is to generate any FFT (Fast Fourier Transform) in hardware from configurable design parameters such as the input size and the amount of stages. This would take some short sound clip and turn it into the frequency domain. In order to see some change to our signal, we plan to add some simple signal processing in the form of a filter (e.g. filtering low frequencies). Afterwards, we apply inverse-FFT to get the signal back into the time domain, such that we can output the processed signal on a small speaker.

### Authors:
- Marilouise Arbøl - (s214401)
- Sebastian Holdt - (s235475)
- Mads Pedersen - (s235472)
- Frederik Lauritz Udby - (s224781)
- Robert Yoo - (s253067)

## Features
The projects central feature is a parameterized, hardware-based audio pipeline that demonstrates how FFT analysis, frequency filtering, and inverse transformation can be combined to process sound. The most important features are listed below. (Not ordered by importance)
- **Configurable FFT size and sample width:** Transform length and input width are design parameters. The transform supports sizes that are powers of two; the integrated audio design defaults to 32 samples and 8-bit input.
- **Forward FFT:** Converts a frame of real audio samples into complex frequency-domain data using a radix-2 FFT.
- **Inverse FFT:** Converts the filtered frequency-domain data back into time-domain samples. 
- **Frequency-domain filtering:** A 16-bit mask controls which groups of frequency bins pass through and which are zeroed. The bin mapping accounts for the FFT's mirrored spectrum.
- **Complete audio-processing chain:** The integrated design captures a block of audio, runs the FFT, applies the filter, performs the inverse FFT, and makes the processed samples available for playback. 
- **Microphone input:** Accepts a PDM microphone signal, decimates it to PCM samples, and captures samples for processing.
- **Frame interpolation:** Overlapping IFFT frames are crossfaded with linear interpolation before playback. Each processing pass starts with fresh interpolation history.
- **Speaker output:** Outputs processed audio through a PWM speaker interface.
- **Hardware generation and testing:** The chisel design can generate Verilog, and the repository includes tests for transform behavior, filtering, audio I/O, and top-level integration. 

### Current Limitations

## System Overview

![AudioTop system overview showing capture, overlapping FFT processing, and playback](figures/system-overview.svg)

Generated output directories (`generated/`, `target/`, `test_run_dir/` and
`vivado/build/`) are omitted from the source tree above.

## Build and Run (Prone to change)

### Prerequisites

- **Java 17** and **sbt** to compile the Chisel design and generate Verilog.
- **GNU Make** to use the project build targets.
- **Python 3** with the packages in `requirements.txt` for waveform generation and co-simulation.
- **Verilator** and a C++ compiler for tests that use native simulation. CI uses Verilator 5.044 and Clang.
- **AMD Vivado** on the command line and a **Nexys A7-100T** board for FPGA builds and programming. Vivado is not required for Scala compilation or Verilog generation.

(Steps are generated with the help from my good friend and partner in crime, Copilot) 
(Therefore, we should probably take a proper look at them at some later time)

The commands below are run from the main directory:

```bash
cd fft
python3 -m pip install -r requirements.txt
```

### Compile and generate Verilog

Compile the Scala and Chisel sources:

```bash
sbt compile
```

Generate the microphone-to-speaker audio design:

```bash
make rtl TOP=AudioTop
```

Generated files are written to `generated/`. The defaults are 32 samples and an 8-bit sample width. Override them when generating the design, for example:

```bash
make rtl TOP=AudioTop SAMPLES=64 WIDTH=8
```

`SAMPLES` must be a power of two and at least 2. The supplied AudioTop FPGA constraints are for an 8-bit output, so use `WIDTH=8` with those constraints.

AudioTop uses 50% frame overlap by default (`OVERLAP_SAMPLES=SAMPLES/2`).
Frames advance by `SAMPLES - OVERLAP_SAMPLES`; the blended head of each frame
replaces the preceding frame's tail. Partial final frames are zero-padded for
processing and trimmed when stored, preserving the recording length. Use
`OVERLAP_SAMPLES=0` to disable interpolation. Otherwise, overlap must be a power
of two from 2 through `SAMPLES/2`; use zero for a two-sample transform.
For example:

```bash
make rtl TOP=AudioTop SAMPLES=32 OVERLAP_SAMPLES=16
```

*The default Makefile top is `UartTop`; select `TOP=AudioTop` explicitly for the FFT audio pipeline. `UartTop` currently uses `EmptyDsp`, not the FFT/filter/IFFT pipeline.* 
**(This will change when we are done with everything?)**

### Build and program the FPGA

With Vivado available on `PATH`, generate the audio design and build a bitstream for the Nexys A7-100T:

```bash
make fpga TOP=AudioTop
```

The bitstream is written to `vivado/build/fft.bit`. Connect the board and program the already-built bitstream on Linux with:

```bash
make fpga-flash
```

This programming target uses Vivado's hardware server; ensure the board is detected and the server is available. The board constraints assign reset to the center button, capture start to the up button, and the 16 filter-mask bits to the switches. A switch set to 1 passes its mapped frequency bins; 0 suppresses them. Set the switches before starting capture.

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


## Using the Board

### Buttons and Filter Switches

### Status LEDs

### Capture, Process and Playback

### Reprocessing an Existing Recording

## Project Structure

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

## Design and implementation

### Audio capture and input buffer

### PDM-to-PCM Conversion
The onboard microphone represents sound using **Pulse Density Modulation (PDM)**. A stream of single bits in which the density of ones reflects the signal's amplitude. The FFT operates on numerical samples, so the microphone data must first be converted to **Pulse Code Modulation (PCM)**.

The `Microphone` module connects two stages. First, the Verilog `PdmDes` module generates the microphone clock, samples the incoming stream, and collects it into 16-bit words. each word is passed to the Chisel `PCM` module along with a *valid* signal. 

The `PCM` module counts the ones in ten consecutive words, giving one count for every 160 PDM bits. It then subtracts the midpoint of 80, so an equal number of ones and zeroes represents zero amplitude. Counts above or below that midpoint then represents positive and negative values. Finally, the result is scaled into a signed 8-bit sample, and a *valid* signal indicates when that sample is ready to be stored for processing. 

This reduction from 160 PDM bits to one PCM sample is called *decimation*. With the microphone clock running at approximately 2 MHz, it produces samples at approximately 12.5 kHz. The resulting block of PCM samples can then be passed to the FFT. 

**(For a more in-depth/detailed description of the different modules that make up this functionality, imagine that we have a separate readme file located near the files)**
 
### Recording Memory and Frame Transfers

#### Original and Processed Recording Memories

#### Frame Loading and Storage

### FFT 

#### Sequential Radix-2 Architecture
We are using fixed-point integer arithmetic to represent fractions as whole integers, scaled to a fixed radix of 2. This is useful for hardware with limited memory and compute as it avoids expensive floating-point units (FPU) and constant step spacing.

#### Butterfly operations
The butterfly operation is the basic calculation used in the Radix-2 FFT and IFFT. A single operation combines two complex values and produces two new values. For two complex inputs **A** and **B**, a butterfly first multiplies **B** by a complex coefficient called the *twiddle factor* **W**. It then adds and subtracts the result.
**Math is here**
$$T = W*B, Y_0 = A + T, Y_1 = A-T$$
The twiddle factor controls how the frequency-domain parts are combined. For the inverse FFT, it has the form: 
**Math is here**
$$W=cos(theta)+i*sin(theta)$$
The angle depends on the butterfly's position and the current stage. The Forward FFT uses the opposite sign for the imaginary part. 

### Fixed-Point Arithmetic

#### Sample Widths and Bit Growth

#### Twiddle Factors and Division by 127
Twiddle factors are complex roots-of-unity constants used in Fast Fourier Transform (FFT) algorithms to adjust phase when combining smaller transforms into larger ones. Our Twiddle factors are precomputed to save on hardware.
1. cos/sin are quantized to [-127, 127] using Math.round.
2. Complex multiplication is rescaled by dividing by 127.

#### Rounding, Truncation and Overflow
When dividing by 127, results are truncated towards 0. 

### Frequency-Domain Filter
We apply a simple bandpass filter between FFT and IFFT, as more of a proof-of-concept. The filter could be made more complex depending on user need.

### Inverse FFT
The **Inverse Fast Fourier Transform (IFFT)** combines these frequency components to reconstruct a sequence of time-domain samples. This produces a modified version of the original sound, reflecting the frequencies retained or removed by the frequency-domain filter. 

The audio pipeline uses the `IFFTSeq` module, which receives one complex frequency valie at a time. Each value has a real and an imaginary component (Maybe leave out this, because it would be described earlier), both of which are used in the calculation. The module collects a complete block of values before processing it. This block size is configurable and must be a power of 2. 

`IFFTSeq` uses the same sequential radix-2 core as the forward FFT, configured to perform the inverse transform. The core stores incoming values in bit-reversed order and processes them through a series of butterfly operations. Calculations are spread over multiple clock cycles, with intermediate results stored in memory. The inverse transform uses coefficients with the opposite sine sign to the forward transform and divides results by two at each stage to normalize the output. For a transform of *N* samples, there are Log2(N) stages, so the combined effect is a division by *N*. 

The hardware performs these calculations using signed integers rather than floating-points. The sine and cosine coefficients are scaled by 127 and rounded to integers, and after the multiplication steps, the result is divided by 127 to scale down again. Intermediate values are stored in memory between stages, and divisions truncate toward zero. Therefore the hardware implementation produces a result which is an approximation of the mathematical inverse FFT. 

Once processing is complete, the reconstructed samples are sent out in their original time order using a ready/valid interface. In the audio pipeline, only the real part of each output is stored for the playback. Because the arithmetic uses finite-width integers, rounding and truncation will introduce small differences in the audio returned by the IFFT compared to the original audio sample.

### Frame Overlap and Linear Interpolation

#### Overlapping Frames and Crossfading

#### Interpolation History and Reprocessing

#### First and Final Frame Handling

### Output Buffer and Speaker Interface

### Top-Level Audio Controller

#### State Machine and Frame Scheduling

#### Button Synchronization and Request Priority

#### Filter Mask Latching

## Testing

The project uses **ScalaTest** and **ChiselTest** to simulate hardware modules and check their outputs against expected values. The tests cover individual components, the FFT processing chain, and the top-level audio controller. Some tests uses Verilator to simulate the Verilog microphone and integrated hardware. 

### FFT and Inverse FFT
#### Sequential transforms
`Radix2SeqTest` checks both the sequential FFT and the inverse FFT with *2, 4, 32, 64,* and *128* samples. Each output's real and imaginary components are compared exactly with a fixed-point Scala software reference model that reproduces the hardware's arithmetic and width handling. 

The inputs include zeroes, constant values, positive and negative impulses, alternating values, sine and cosine waves, combined frequencies, and reproducible random data. Multiple frames are processed in sequence to check that the transform returns its input-loading state correctly. 

The tests also introduces pauses on the streaming interface. They check that the output remains valid and unchanged while the receiver is not ready, and that input is not accepted while the transform is computing or outputting a frame. For frames without pauses , the expected cycle count is checked. 

`IFFTSeqTest` also compares the inverse transform against the software reference for complex inputs. A separate round-trip test sends a 32-sample frame through the FFT and IFFT and checks that the reconstructed real samples are within 2 units **(Should be compared to exact?)** of the input and the imaginary components are within 2 units of zero **(Same question)**.

#### Combinational transforms
`FFTHardwareTest` checks the combinational FFT using several signals with recognizable frequency-domain results:
- A constant input produces a nonzero DC bin and zero i nthe other bins.
- An impulse produces an approximately flat spectrum.
- A single-frequency sine wave produces its largest peaks at the expected frequency bin and its mirror. 
- Random inputs are compared with the integer software reference, allowing a difference of up to 2 units per real or imaginary component **(Should be compared to exact?)**

The combinational inverse FFT is also checked with a DC input and random complex frequency values. 

#### Transform memory and arithmetic
The sequential transform uses two memory banks to supply the two values needed for a a butterfly operation. 

### DSP Pipeline and Interpolation Tests

### Recording Buffer and Frame-Transfer Tests

### Microphone and PCM Conversion Tests
The microphone was tested on the board by playing an audio sample. Other than that, we also have a few tests to ensure that it captures input while enabled.

### Speaker Playback and Sample-Timing Tests
In addition to carrying out listening tests where we actually outputted audio, we also have a simulated test that ensures the the PWM output changes with different inputs.

### Top-Level Integration and Configuration Tests
Our test suite also includes tests for Uart, for testing input and output files instead of live audio, confirmation of desired behavior for when audio configurations are wrong, amnd tests for our top level audio module.

### Co-Simulation and Reference Models
Software-only implementations of FFT and IFFT were created to serve as reference models and to assist with testing. Multiple versions were made including one that utilized floating point values and another that used the same Radix-2 infrastructure that our implementation uses. We also created a tool to generate test inputs and included a test for said tool.

### Continuous Integration

GitHub Actions runs the full Scala and Chisel test suite on pushes to `main`,
pull requests targeting `main`, and manual workflow runs. The shared CI workflow
sets up Python 3.12, Java 17, sbt, and Verilator 5.044 with Clang on Ubuntu 24.04,
then generates the sine-wave test input with `make sine` and runs `sbt test`.
Dependency and tool caches reduce setup time, and outdated pull-request runs are
cancelled automatically.

## Results

### FPGA Resource Utilization

### Timing and Processing Latency

### Signal and Spectrum Comparisons

## Future Work
