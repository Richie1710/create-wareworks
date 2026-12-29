package dev.wareworks.content.station;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import dev.wareworks.content.fluid.FluidKey;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * What a fluid filling station's screen shows besides its slots (ADR-095), pushed by {@code FluidFillingMenu} while the
 * screen is open: one row per fluid in the warehouse's stock that a crane can carry, and what the station's status
 * line says. Compared by value, so an unchanged state is never sent again.
 * <p>
 * Bounded: at most {@value #MAX_ROWS} rows (the terminal's fluid bound), the status travels by name. Reading never
 * throws on a status this build does not know, and drops a row whose fluid is unknown here instead of disconnecting.
 *
 * @param rows       the fluids in stock, in {@link FluidKey#ORDER}
 * @param status     what the status line says
 * @param inFlightMb what crane trips carry to the station now (for {@link Status#ON_ITS_WAY})
 */
public record FluidFillingScreenState(List<Row> rows, Status status, long inFlightMb) {
    /** The most fluid rows a state carries. */
    public static final int MAX_ROWS = TerminalFluids.MAX_ROWS;
    /** The state of a screen before the first push. */
    public static final FluidFillingScreenState NONE = new FluidFillingScreenState(List.of(), Status.WAITING, 0L);

    private static final int MAX_NAME = 32;

    /**
     * One fluid of the warehouse.
     *
     * @param fluid       the fluid
     * @param storedMb    what the bays hold of it
     * @param availableMb what this station may still take of it: the bays' fluid less what other lines owe and the
     *                    stock keeper's reserve
     */
    public record Row(FluidKey fluid, long storedMb, long availableMb) {
        public Row {
            Objects.requireNonNull(fluid, "fluid");
            storedMb = Math.max(0L, storedMb);
            availableMb = Math.max(0L, availableMb);
        }
    }

    /** What the station's status line says, the most pressing first. */
    public enum Status {
        /** The station is no member of a warehouse (red). */
        NO_WAREHOUSE(true),
        /** No fluid is selected (hint). */
        NO_FLUID(false),
        /** The input slot is empty (hint). */
        NO_CONTAINER(false),
        /** The containers in the input cannot take the selected fluid (red). */
        UNFILLABLE(true),
        /** The output slot has no room for another filled container (red). */
        OUTPUT_FULL(true),
        /** No crane of the warehouse has a Crane Fluid Tank (red). */
        NO_TANK_CRANE(true),
        /** The bays do not hold one container's need of the fluid that this station may take (red). */
        NOT_IN_STOCK(true),
        /** A crane carries fluid to the station (information). */
        ON_ITS_WAY(false),
        /** Everything is ready; a crane will be sent (information). */
        WAITING(false);

        private final boolean problem;

        Status(boolean problem) {
            this.problem = problem;
        }

        /** Whether the status line names something the player has to fix: drawn red. */
        public boolean problem() {
            return problem;
        }

        /** The status of {@code name}, or empty for a name this build does not know. */
        public static Optional<Status> byName(String name) {
            if (name == null || name.isEmpty())
                return Optional.empty();
            try {
                return Optional.of(valueOf(name.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException unknown) {
                return Optional.empty();
            }
        }
    }

    public FluidFillingScreenState {
        Objects.requireNonNull(status, "status");
        rows = rows == null || rows.isEmpty() ? List.of()
                : List.copyOf(rows.size() <= MAX_ROWS ? rows : rows.subList(0, MAX_ROWS));
        inFlightMb = Math.max(0L, inFlightMb);
    }

    /** The row of {@code fluid}, if the warehouse holds it. */
    public Optional<Row> rowOf(FluidKey fluid) {
        for (Row row : rows) {
            if (row.fluid().equals(fluid))
                return Optional.of(row);
        }
        return Optional.empty();
    }

    /** Writes the rows (length first), the status name and the amount in flight. */
    public void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(rows.size());
        for (Row row : rows) {
            FluidStack.OPTIONAL_STREAM_CODEC.encode(buffer, row.fluid().toStack(1));
            buffer.writeVarLong(row.storedMb());
            buffer.writeVarLong(row.availableMb());
        }
        buffer.writeUtf(status.name(), MAX_NAME);
        buffer.writeVarLong(inFlightMb);
    }

    /** Reads what {@link #write} wrote, bounded at {@value #MAX_ROWS} rows. */
    public static FluidFillingScreenState read(RegistryFriendlyByteBuf buffer) {
        int count = Math.min(Math.max(0, buffer.readVarInt()), MAX_ROWS);
        List<Row> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Optional<FluidKey> fluid = FluidKey.fromStack(FluidStack.OPTIONAL_STREAM_CODEC.decode(buffer));
            long stored = buffer.readVarLong();
            long available = buffer.readVarLong();
            fluid.ifPresent(key -> rows.add(new Row(key, stored, available)));
        }
        Status status = Status.byName(buffer.readUtf(MAX_NAME)).orElse(Status.WAITING);
        return new FluidFillingScreenState(rows, status, buffer.readVarLong());
    }
}
