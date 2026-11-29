"""Compare two signed 8-bit HEX vectors; reference generation uses Scala FFTRadix2."""
import argparse
from pathlib import Path


def wrap_signed(value, width):
    return ((value + (1 << (width - 1))) % (1 << width)) - (1 << (width - 1))


def read_signed_hex(path):
    values = []
    for number, line in enumerate(Path(path).read_text().splitlines(), 1):
        line = line.strip()
        if not line:
            continue
        if len(line) != 2 or any(c not in '0123456789abcdefABCDEF' for c in line):
            raise ValueError(f'{path}:{number}: expected one HEX byte')
        values.append(wrap_signed(int(line, 16), 8))
    return values


def main():
    parser = argparse.ArgumentParser(description='Compare expected and captured FPGA HEX bytes exactly')
    parser.add_argument('expected', type=Path)
    parser.add_argument('actual', type=Path)
    args = parser.parse_args()
    try:
        expected, actual = read_signed_hex(args.expected), read_signed_hex(args.actual)
        if not expected or len(expected) != len(actual):
            raise ValueError(f'Length mismatch or empty input: expected {len(expected)}, actual {len(actual)}')
    except (ValueError, OSError) as exc:
        parser.error(str(exc))
    errors = [(i, e, a) for i, (e, a) in enumerate(zip(expected, actual)) if e != a]
    for i, e, a in errors[:20]:
        print(f'Sample {i}: expected {e}, actual {a}')
    print(f'{"FAIL" if errors else "PASS"}: {len(errors)}/{len(expected)} mismatches; '
          f'MAE={sum(abs(e-a) for e,a in zip(expected,actual))/len(expected):.6f} LSB')
    return int(bool(errors))


if __name__ == '__main__':
    raise SystemExit(main())
