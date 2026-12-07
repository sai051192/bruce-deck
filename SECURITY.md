# Security & Responsible Use

## Authorized use only

Bruce Deck controls a device that performs **real** WiFi attacks — deauth,
ARP net-cut, beacon spam, handshake capture and evil-portal credential capture.
These are powerful and, used against networks you don't own, **illegal** in most
jurisdictions.

Use this software **only** on:

- networks and devices **you own**, or
- networks you have **explicit, written authorization** to test.

You are solely responsible for complying with all applicable laws. The authors
provide this software for education and authorized security testing and accept
no liability for misuse.

## Reporting a vulnerability

If you find a security vulnerability **in the app itself** (not a feature — a
genuine flaw, e.g. credential handling, a crash exploitable by a malicious
device), please report it privately:

- Open a [GitHub security advisory](https://github.com/sai051192/bruce-deck/security/advisories/new), or
- Open an issue marked **[security]** with minimal detail and ask for a private channel.

Please do **not** disclose publicly until a fix is available. We'll acknowledge
within a reasonable time and credit you if you'd like.

## Data handling

Captured credentials and handshakes are sensitive. Bruce Deck stores them only
on-device (the Vault) and never transmits them anywhere. Export and delete them
responsibly.
