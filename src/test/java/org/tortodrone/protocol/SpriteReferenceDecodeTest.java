package org.tortodrone.protocol;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.util.Arrays;

/**
 * Stock admin tools send a derived config's resolved values as a ConfigReference argument map.
 * The sprite editor's derived "Drakon, Divine" carries an int array, which used to be rejected as
 * an unsupported event value and disconnect the client before the invocation could be dispatched.
 */
public final class SpriteReferenceDecodeTest {
    private static final String NET = "com.threerings.presents.net.";
    private static final String DOB = "com.threerings.presents.dobj.";
    private static final String INV = "com.threerings.presents.data.InvocationMarshaller$";

    public static void main(String[] args) throws Exception {
        var invocation = invocation(3);
        check(
                invocation.method() == 7 && invocation.arguments().size() == 2,
                "the sprite create invocation decodes both of its arguments");
        var reference = (org.tortodrone.core.wire.ConfigReference)
                invocation.arguments().get(0);
        check(reference.name().equals("Drakon, Divine"), "the derived sprite keeps its own config name");
        check(
                reference.arguments().get("Colors") instanceof int[] colors
                        && Arrays.equals(colors, new int[] {1, 2, 3}),
                "the derived sprite's int array decodes as argument values");
        check(
                invocation.arguments().get(1) instanceof SessionDecoder.Listener listener && listener.requestId() == 4,
                "the confirm listener follows the reference without desync");
        refuse(() -> invocation(1025)); // one past the int array bound
        System.out.println("PASS: derived sprite references decode their int array arguments");
    }

    private static SessionDecoder.Invocation invocation(int colors) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeUTF(NET + "ForwardEventRequest");
        out.writeShort(1);
        out.writeUTF(DOB + "InvocationRequestEvent");
        out.writeInt(1002);
        out.writeInt(26);
        out.writeByte(7);
        out.writeBoolean(true);
        out.writeInt(2);
        out.writeUTF("com.threerings.config.ConfigReference");
        out.writeShort(-1);
        out.writeUTF("Drakon, Divine");
        out.writeUTF("com.threerings.config.ArgumentMap");
        out.writeInt(1);
        out.writeShort(-2);
        out.writeUTF("Colors");
        out.writeUTF("[I");
        out.writeInt(colors);
        for (int i = 0; i < colors; i++) out.writeInt(i + 1);
        out.writeUTF(INV + "ConfirmMarshaller");
        out.writeShort(4);
        return (SessionDecoder.Invocation) new SessionDecoder(in -> in.readUTF())
                .decode(bytes.toByteArray())
                .getFirst()
                .event();
    }

    private static void refuse(Action action) throws Exception {
        try {
            action.run();
        } catch (SessionDecoder.Rejected expected) {
            return;
        }
        throw new AssertionError("An oversized derived-config array must be rejected");
    }

    @FunctionalInterface
    private interface Action {
        void run() throws Exception;
    }
}
