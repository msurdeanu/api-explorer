package org.apiexplorer.storage;

import org.apiexplorer.domain.ApiException;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Locale;

/**
 * Encrypts with the key which Windows keeps for each user (DPAPI), so another user or another computer cannot read the
 * result. There is no such thing on the other operating systems.
 */
public class SecretCipher {

    /** Fail instead of asking something in a window. */
    private static final int NO_WINDOW = 1;
    /** The length, and the address of the bytes. */
    private static final MemoryLayout BLOB = MemoryLayout.structLayout(ValueLayout.JAVA_INT, MemoryLayout.paddingLayout(4), ValueLayout.ADDRESS);
    private static final long ADDRESS_OFFSET = 8;

    private final boolean available = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");

    public boolean isAvailable() {
        return available;
    }

    public byte[] encrypt(byte[] secret) {
        return call("CryptProtectData", secret);
    }

    public byte[] decrypt(byte[] encrypted) {
        return call("CryptUnprotectData", encrypted);
    }

    /**
     * The two functions take the same parameters: the input, a description, the entropy, a reserved one, the window, the
     * flags and the output.
     */
    private static byte[] call(String function, byte[] input) {
        try (var arena = Arena.ofConfined()) {
            final var address = ValueLayout.ADDRESS;
            final var descriptor = FunctionDescriptor.of(ValueLayout.JAVA_INT, address, address, address, address, address, ValueLayout.JAVA_INT, address);
            final var handle = find(arena, "crypt32", function, descriptor);
            final var free = find(arena, "kernel32", "LocalFree", FunctionDescriptor.of(address, address));
            final var source = arena.allocate(BLOB);
            source.set(ValueLayout.JAVA_INT, 0, input.length);
            source.set(address, ADDRESS_OFFSET, arena.allocateFrom(ValueLayout.JAVA_BYTE, input));
            final var target = arena.allocate(BLOB);
            final var none = MemorySegment.NULL;
            if ((int) handle.invokeExact(source, none, none, none, none, NO_WINDOW, target) == 0) {
                throw new ApiException("Windows refused to encrypt or to decrypt the secrets.");
            }
            final var result = target.get(address, ADDRESS_OFFSET);
            final var bytes = result.reinterpret(target.get(ValueLayout.JAVA_INT, 0)).toArray(ValueLayout.JAVA_BYTE);
            final var left = (MemorySegment) free.invokeExact(result);
            return MemorySegment.NULL.equals(left) ? bytes : bytes.clone();
        } catch (ApiException exception) {
            throw exception;
        } catch (Throwable exception) {
            throw new ApiException("The encryption of Windows could not be used.", exception);
        }
    }

    private static MethodHandle find(Arena arena, String library, String function, FunctionDescriptor descriptor) {
        return Linker.nativeLinker().downcallHandle(SymbolLookup.libraryLookup(library, arena).findOrThrow(function), descriptor);
    }

}
