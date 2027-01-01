# Security Policy

## Supported Versions

Only the latest release receives security fixes. Run the current version.

## Reporting a Vulnerability

Please report security issues privately to hnacho@proton.me, not as public
GitHub issues. Include:

- The affected version.
- Steps to reproduce or a proof of concept.
- The impact you see (what an attacker could do).

You can expect an acknowledgement within a few days. If the issue is
confirmed, the fix ships in the next release and you get credit in the
changelog unless you prefer otherwise.

## Scope Notes

Gallery is a local Android app. It reads the system MediaStore and keeps its
own metadata in app storage. There is no network backend. Problems in Honor's
original app or in Android's MediaStore belong to their own projects, but if
you are unsure where a problem lives, report it here anyway and it will be
routed.

## The Private Vault

What the vault does and does not protect, so that a report can tell a defect
from a known limit.

### What it does

- Each file is encrypted with its own key, and that key with the public key of
  the vault. The private key of the vault is stored encrypted twice: for a key
  pair in the Android Keystore, and for the recovery code.
- The index is encrypted too: each entry's name, album, type, dates, dimensions
  and size live in a sealed record, one per entry, that only an open vault can
  read.
- The note, the people named and the own album of an item go into that record
  when it moves to the vault, and come back when it is restored. What an earlier
  version left outside is taken in the next time the vault opens.
- Opening the vault takes one use of the Keystore pair, and the Keystore only
  allows it after a strong biometric or the screen lock credential, every
  time. Weak biometrics do not count.
- The key file is authenticated. If someone changes the public key or the id
  of the vault in it, neither the device nor the recovery code opens it.
- A new recovery code replaces the previous one only when the user confirms
  it, and only while the vault is open.

### What it does not do

- Adding files asks for nothing, by design: it only takes the public key. That
  key is read from the app's own storage, so code that already runs as the app
  could put another one there. Files added from then on would be encrypted for
  someone else, their originals would be deleted, and nobody would notice until
  the next time the vault is opened. No check before that would help, as such
  code could satisfy it too.
- The index still leaks a little: how many entries there are, the size of each
  encrypted file, when each file and record was last written, the length of a
  file's name and album, and, for records left behind by an earlier vault, the
  id of that vault (which only says they cannot be opened here). A record's
  size follows the length of the entry it seals, so a name or an album is only
  hidden by its letters, not by its length.
- Once open, the vault is as safe as the unlocked device. Android offers no way
  to erase a private key from memory: it goes some time after the vault locks.

### The recovery code

- The code and a copy of the app's storage are enough to open the vault on any
  computer, without the device. This includes a code seen while it was on the
  screen. Keep it on paper or in a password manager, not on the phone.
- Changing the code does not affect copies of the storage made before: the old
  code still opens them.
- Changing the code does not replace the key pair of the vault. Whoever has the
  old code and an old copy of the storage has the private key, and with it can
  also decrypt the files added later, if they get hold of them. There is no way
  to replace that pair yet.
- Uninstalling the app or clearing its data destroys the vault, and the code
  cannot bring it back.
- The window with the code blocks screenshots, but it is still text on a
  screen. Accessibility tools can read it, and a code copied from the field
  where it is typed goes to the clipboard as any other text.
- Removing the screen lock destroys the Keystore pair. From then on only the
  recovery code opens the vault. Without it the files are lost.

### Files from older versions

- Versions up to 0.1.4 encrypted everything with one Keystore key that asks
  for no authentication. Those files are converted the next time the vault is
  opened, and that key is deleted when none is left. Until then, code running
  as the app can decrypt them without the user.
- Their index entries stay in the plaintext document until then too: the name,
  album, type, dates and size of a file that has not been converted can be read
  without opening the vault. The conversion runs on the first open after the
  upgrade, and the plaintext entry stays if it does not finish.
- The old key stays for as long as anything is left in the old folder. A
  damaged file, or one that the app does not list, keeps it there for good, and
  the app has no way to delete a file that it does not list. Files already
  converted do not depend on that key.
- A video or a restore that is reading an old file when the old key is deleted
  can fail. Its converted copy is already in place, so trying again works.

### Backups and tests

- The app opts out of Android's backup (`android:allowBackup="false"`). Device
  to device transfer tools of some manufacturers may ignore that. The Keystore
  pair never leaves the device, so what they copy opens only with the recovery
  code.
- This has been checked by hand on emulators with Android 15 (API 35) and API
  37, with a software Keystore and a PIN as the screen lock: setting up the
  vault, converting one from 0.1.4 with two interruptions, adding videos of 68
  MB and 227 MB while locked, changing the code, losing the key by removing the
  screen lock, recovering with the code, and starting a new vault.
- This has not been checked: a hardware-backed Keystore (TEE or StrongBox), a
  fingerprint, face unlock of any class, or a real phone.
