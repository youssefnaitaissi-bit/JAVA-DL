package ma.exercise;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Manages SQLite persistence, schema initialization, queries, and ACID transactions for {@link Produit} records.
 */
public class Database implements AutoCloseable {

    private static final String DEFAULT_DB_URL = "jdbc:sqlite:products.db";

    private static final String CREATE_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS produit (
                id INTEGER PRIMARY KEY,
                nom TEXT NOT NULL,
                prix REAL NOT NULL,
                quantite INTEGER NOT NULL
            )
            """;

    private static final String UPSERT_SQL = """
            INSERT INTO produit (id, nom, prix, quantite)
            VALUES (?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                nom = excluded.nom,
                prix = excluded.prix,
                quantite = excluded.quantite
            """;

    private static final String SELECT_ALL_SQL = """
            SELECT id, nom, prix, quantite
            FROM produit
            ORDER BY id ASC
            """;

    private final Connection connection;

    /**
     * Opens a connection to the default SQLite database ({@code products.db}) and ensures the schema exists.
     *
     * @throws SQLException if the database connection or schema initialization fails
     */
    public Database() throws SQLException {
        this(DEFAULT_DB_URL);
    }

    /**
     * Opens a connection to the specified SQLite database file and ensures the schema exists.
     *
     * @param dbFile path to the SQLite database file
     * @throws SQLException if the database connection or schema initialization fails
     */
    public Database(Path dbFile) throws SQLException {
        this("jdbc:sqlite:" + dbFile.toAbsolutePath());
    }

    /**
     * Opens a connection using the given JDBC URL and ensures the {@code produit} table exists.
     *
     * @param jdbcUrl SQLite JDBC connection URL
     * @throws SQLException if the database connection or schema initialization fails
     */
    public Database(String jdbcUrl) throws SQLException {
        this.connection = DriverManager.getConnection(jdbcUrl);
        initializeSchema();
    }

    private void initializeSchema() throws SQLException {
        ensureOpen();
        try (Statement stmt = connection.createStatement()) {
            stmt.execute(CREATE_TABLE_SQL);
        }
    }

    /**
     * Persists all given products atomically inside a single database transaction.
     * Existing products with the same ID are updated; any failure rolls back the entire batch.
     *
     * @param produits list of validated products to insert or update
     * @throws SQLException if the database is unavailable or any SQL error occurs
     */
    public void persist(List<Produit> produits) throws SQLException {
        ensureOpen();
        if (produits == null || produits.isEmpty()) {
            return;
        }

        boolean originalAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement ps = connection.prepareStatement(UPSERT_SQL)) {
            for (Produit produit : produits) {
                ps.setInt(1, produit.getId());
                ps.setString(2, produit.getNom());
                ps.setDouble(3, produit.getPrix().doubleValue());
                ps.setInt(4, produit.getQuantite());
                ps.addBatch();
            }
            ps.executeBatch();
            connection.commit();
        } catch (SQLException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackEx) {
                e.addSuppressed(rollbackEx);
            }
            throw e;
        } finally {
            try {
                connection.setAutoCommit(originalAutoCommit);
            } catch (SQLException ignored) {
                // Keep original exception if connection failed during rollback/close
            }
        }
    }

    /**
     * Retrieves all products stored in the SQLite database ordered by ID.
     *
     * @return list of all persisted products
     * @throws SQLException if the query fails or the connection is closed
     */
    public List<Produit> allProduits() throws SQLException {
        ensureOpen();
        List<Produit> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(SELECT_ALL_SQL);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int id = rs.getInt("id");
                String nom = rs.getString("nom");
                BigDecimal prix = BigDecimal.valueOf(rs.getDouble("prix"));
                int quantite = rs.getInt("quantite");
                result.add(new Produit(id, nom, prix, quantite));
            }
        }
        return result;
    }

    private void ensureOpen() throws SQLException {
        if (connection == null || connection.isClosed()) {
            throw new SQLException("Database connection is closed or unavailable.");
        }
    }

    /**
     * Closes the underlying SQLite JDBC connection.
     *
     * @throws SQLException if closing the connection fails
     */
    @Override
    public void close() throws SQLException {
        if (connection != null && !connection.isClosed()) {
            connection.close();
        }
    }
}
