package ma.exercise;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Orchestrates scanning the input directory, parsing and validating JSON product files,
 * persisting valid products to SQLite, and moving processed files to output or error directories.
 */
public class FileProcessor {

    /**
     * Summary statistics and error details produced by a batch run of {@link #processAll()}.
     */
    public record ProcessingResult(
            int filesProcessed,
            int filesSucceeded,
            int filesFailed,
            int productsSaved,
            List<String> errors
    ) {
        public ProcessingResult {
            errors = List.copyOf(errors);
        }
    }

    private final Path inputDir;
    private final Path outputDir;
    private final Path errorDir;
    private final Database database;
    private final ObjectMapper objectMapper;

    /**
     * Creates a processor using the default {@code input} and {@code output} directories.
     *
     * @param database database layer for persisting products
     * @throws IOException if the required directories cannot be created
     */
    public FileProcessor(Database database) throws IOException {
        this(Paths.get("input"), Paths.get("output"), database);
    }

    /**
     * Creates a processor with explicit input and output directories (errors go to {@code outputDir/error}).
     *
     * @param inputDir  directory containing incoming JSON files
     * @param outputDir directory where successfully processed files are moved
     * @param database  database layer for persisting products
     * @throws IOException if the required directories cannot be created
     */
    public FileProcessor(Path inputDir, Path outputDir, Database database) throws IOException {
        this.inputDir = Objects.requireNonNull(inputDir, "inputDir must not be null");
        this.outputDir = Objects.requireNonNull(outputDir, "outputDir must not be null");
        this.errorDir = outputDir.resolve("error");
        this.database = Objects.requireNonNull(database, "database must not be null");
        this.objectMapper = new ObjectMapper();
        ensureDirectories();
    }

    private void ensureDirectories() throws IOException {
        Files.createDirectories(inputDir);
        Files.createDirectories(outputDir);
        Files.createDirectories(errorDir);
    }

    /**
     * Scans {@code inputDir} for {@code .json} files and processes each file independently.
     *
     * @return aggregate processing statistics and any per-file error messages
     * @throws TransformedFileException if the input directory itself cannot be listed
     */
    public ProcessingResult processAll() throws TransformedFileException {
        List<Path> jsonFiles = findJsonFiles();
        int succeeded = 0;
        int failed = 0;
        int productsSaved = 0;
        List<String> errors = new ArrayList<>();

        for (Path jsonFile : jsonFiles) {
            try {
                int count = processFile(jsonFile);
                succeeded++;
                productsSaved += count;
            } catch (TransformedFileException e) {
                failed++;
                errors.add(jsonFile.getFileName() + ": " + e.getMessage());
            }
        }

        return new ProcessingResult(jsonFiles.size(), succeeded, failed, productsSaved, errors);
    }

    /**
     * Finds all regular {@code .json} files directly inside {@code inputDir}.
     *
     * @return sorted list of JSON file paths
     * @throws TransformedFileException if reading the input directory fails
     */
    public List<Path> findJsonFiles() throws TransformedFileException {
        try (Stream<Path> entries = Files.list(inputDir)) {
            return entries
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".json"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            throw new TransformedFileException("Impossible de lire le répertoire d'entrée : " + inputDir, e);
        }
    }

    /**
     * Reads, parses, validates, and persists a single JSON file, then moves it to {@code output}
     * on success or {@code output/error} on failure.
     *
     * @param file path to the JSON file
     * @return number of products persisted from the file
     * @throws TransformedFileException if parsing, validation, database persistence, or file movement fails
     */
    public int processFile(Path file) throws TransformedFileException {
        try {
            List<Produit> produits = parseAndValidate(file);
            try {
                database.persist(produits);
            } catch (SQLException e) {
                throw new TransformedFileException(
                        "Erreur de base de données lors de l'enregistrement de " + file.getFileName() + " : " + e.getMessage(),
                        e
                );
            }
            moveFile(file, outputDir.resolve(file.getFileName()));
            return produits.size();
        } catch (TransformedFileException e) {
            moveToErrorSafely(file, e);
            throw e;
        }
    }

    /**
     * Reads and validates JSON content into a {@link List} of {@link Produit} objects.
     *
     * @param file path to the JSON file
     * @return validated list of products (may be empty if the JSON file is {@code []})
     * @throws TransformedFileException if the file cannot be read, contains invalid JSON, or fails validation
     */
    public List<Produit> parseAndValidate(Path file) throws TransformedFileException {
        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new TransformedFileException("Impossible de lire le fichier : " + file.getFileName(), e);
        }

        if (content.isBlank()) {
            throw new TransformedFileException("Le fichier JSON est vide : " + file.getFileName());
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(content);
        } catch (JsonProcessingException e) {
            throw new TransformedFileException("Syntaxe JSON invalide dans " + file.getFileName() + " : " + e.getOriginalMessage(), e);
        }

        if (root == null || !root.isArray()) {
            throw new TransformedFileException("Le JSON doit être un tableau de produits dans " + file.getFileName());
        }

        List<Produit> produits = new ArrayList<>();
        for (int i = 0; i < root.size(); i++) {
            JsonNode item = root.get(i);
            Produit produit = validateAndConvert(item, i, file.getFileName().toString());
            produits.add(produit);
        }
        return produits;
    }

    private Produit validateAndConvert(JsonNode item, int index, String fileName) throws TransformedFileException {
        if (item == null || !item.isObject()) {
            throw new TransformedFileException(
                    "Élément invalide à l'index " + index + " dans " + fileName + " : un objet JSON est attendu.");
        }

        JsonNode idNode = item.get("id");
        if (idNode == null || idNode.isNull() || !idNode.isIntegralNumber() || !idNode.canConvertToInt()) {
            throw new TransformedFileException(
                    "Attribut 'id' manquant ou invalide à l'index " + index + " dans " + fileName + ".");
        }
        int id = idNode.asInt();
        if (id < 0) {
            throw new TransformedFileException(
                    "L'attribut 'id' doit être positif ou nul à l'index " + index + " dans " + fileName + ".");
        }

        JsonNode nomNode = item.get("nom");
        if (nomNode == null || nomNode.isNull() || !nomNode.isTextual() || nomNode.asText().trim().isEmpty()) {
            throw new TransformedFileException(
                    "Attribut 'nom' manquant ou vide à l'index " + index + " dans " + fileName + ".");
        }

        JsonNode prixNode = item.get("prix");
        if (prixNode == null || prixNode.isNull() || !prixNode.isNumber()) {
            throw new TransformedFileException(
                    "Attribut 'prix' manquant ou invalide à l'index " + index + " dans " + fileName + ".");
        }
        BigDecimal prix = prixNode.decimalValue();
        if (prix.compareTo(BigDecimal.ZERO) < 0) {
            throw new TransformedFileException(
                    "L'attribut 'prix' ne peut pas être négatif à l'index " + index + " dans " + fileName + ".");
        }

        JsonNode quantiteNode = item.get("quantite");
        if (quantiteNode == null || quantiteNode.isNull() || !quantiteNode.isIntegralNumber() || !quantiteNode.canConvertToInt()) {
            throw new TransformedFileException(
                    "Attribut 'quantite' manquant ou invalide à l'index " + index + " dans " + fileName + ".");
        }
        int quantite = quantiteNode.asInt();
        if (quantite < 0) {
            throw new TransformedFileException(
                    "L'attribut 'quantite' ne peut pas être négatif à l'index " + index + " dans " + fileName + ".");
        }

        try {
            Produit produit = objectMapper.treeToValue(item, Produit.class);
            produit.setNom(produit.getNom().trim());
            produit.setPrix(prix);
            return produit;
        } catch (JsonProcessingException e) {
            throw new TransformedFileException(
                    "Erreur de désérialisation à l'index " + index + " dans " + fileName + ".", e);
        }
    }

    private void moveFile(Path source, Path destination) throws TransformedFileException {
        try {
            Files.createDirectories(destination.getParent());
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new TransformedFileException(
                    "Impossible de déplacer le fichier " + source.getFileName() + " vers " + destination, e);
        }
    }

    private void moveToErrorSafely(Path source, TransformedFileException originalException) {
        if (!Files.exists(source)) {
            return;
        }
        try {
            Files.createDirectories(errorDir);
            Files.move(source, errorDir.resolve(source.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException moveEx) {
            originalException.addSuppressed(moveEx);
        }
    }

    public Path getInputDir() {
        return inputDir;
    }

    public Path getOutputDir() {
        return outputDir;
    }

    public Path getErrorDir() {
        return errorDir;
    }
}
