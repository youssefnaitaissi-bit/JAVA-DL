package ma.exercise;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileProcessorTest {

    @TempDir
    Path tempDir;

    private Path inputDir;
    private Path outputDir;
    private Path errorDir;
    private Path dbFile;
    private Database database;
    private FileProcessor processor;

    @BeforeEach
    void setUp() throws Exception {
        inputDir = tempDir.resolve("input");
        outputDir = tempDir.resolve("output");
        errorDir = outputDir.resolve("error");
        dbFile = tempDir.resolve("test-products.db");
        database = new Database(dbFile);
        processor = new FileProcessor(inputDir, outputDir, database);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (database != null) {
            database.close();
        }
    }

    @Test
    void validJsonWithSeveralProductsSavesToDbAndMovesToOutput() throws Exception {
        Path validFile = inputDir.resolve("produits.json");
        Files.writeString(validFile, """
                [
                    {"id": 1, "nom": "Laptop", "prix": 7500.0, "quantite": 10},
                    {"id": 2, "nom": "Mouse", "prix": 150.5, "quantite": 50}
                ]
                """);

        FileProcessor.ProcessingResult result = processor.processAll();

        assertEquals(1, result.filesProcessed());
        assertEquals(1, result.filesSucceeded());
        assertEquals(0, result.filesFailed());
        assertEquals(2, result.productsSaved());
        assertTrue(result.errors().isEmpty());

        assertFalse(Files.exists(validFile));
        assertTrue(Files.exists(outputDir.resolve("produits.json")));
        assertFalse(Files.exists(errorDir.resolve("produits.json")));

        List<Produit> stored = database.allProduits();
        assertEquals(2, stored.size());
        assertEquals("Laptop", stored.get(0).getNom());
        assertEquals(0, new BigDecimal("7500.0").compareTo(stored.get(0).getPrix()));
        assertEquals(10, stored.get(0).getQuantite());
        assertEquals("Mouse", stored.get(1).getNom());
        assertEquals(0, new BigDecimal("150.5").compareTo(stored.get(1).getPrix()));
        assertEquals(50, stored.get(1).getQuantite());
    }

    @Test
    void invalidJsonSyntaxThrowsCustomExceptionAndMovesToError() throws Exception {
        Path brokenFile = inputDir.resolve("broken.json");
        Files.writeString(brokenFile, "{ not valid json [");

        TransformedFileException ex = assertThrows(
                TransformedFileException.class,
                () -> processor.processFile(brokenFile)
        );
        assertNotNull(ex.getCause());
        assertFalse(Files.exists(brokenFile));
        assertTrue(Files.exists(errorDir.resolve("broken.json")));
        assertFalse(Files.exists(outputDir.resolve("broken.json")));
        assertTrue(database.allProduits().isEmpty());
    }

    @Test
    void missingProductAttributesTriggersValidationErrorAndMovesToError() throws Exception {
        Path missingAttrFile = inputDir.resolve("missing-attr.json");
        Files.writeString(missingAttrFile, """
                [
                    {"id": 1, "nom": "Laptop", "prix": 7500.0, "quantite": 10},
                    {"id": 2, "nom": "", "prix": 150.0}
                ]
                """);

        assertThrows(TransformedFileException.class, () -> processor.processFile(missingAttrFile));
        assertFalse(Files.exists(missingAttrFile));
        assertTrue(Files.exists(errorDir.resolve("missing-attr.json")));
        assertTrue(database.allProduits().isEmpty());
    }

    @Test
    void negativePriceOrQuantityTriggersValidationError() throws Exception {
        Path negativePriceFile = inputDir.resolve("negative.json");
        Files.writeString(negativePriceFile, """
                [
                    {"id": 5, "nom": "Screen", "prix": -20.0, "quantite": 3}
                ]
                """);

        assertThrows(TransformedFileException.class, () -> processor.processFile(negativePriceFile));
        assertTrue(Files.exists(errorDir.resolve("negative.json")));
        assertTrue(database.allProduits().isEmpty());
    }

    @Test
    void emptyJsonArrayProcessesSuccessfullyWithZeroProducts() throws Exception {
        Path emptyArrayFile = inputDir.resolve("empty.json");
        Files.writeString(emptyArrayFile, "[]");

        FileProcessor.ProcessingResult result = processor.processAll();

        assertEquals(1, result.filesProcessed());
        assertEquals(1, result.filesSucceeded());
        assertEquals(0, result.filesFailed());
        assertEquals(0, result.productsSaved());
        assertFalse(Files.exists(emptyArrayFile));
        assertTrue(Files.exists(outputDir.resolve("empty.json")));
        assertTrue(database.allProduits().isEmpty());
    }

    @Test
    void emptyInputDirectoryProcessesNoFiles() throws Exception {
        FileProcessor.ProcessingResult result = processor.processAll();

        assertEquals(0, result.filesProcessed());
        assertEquals(0, result.filesSucceeded());
        assertEquals(0, result.filesFailed());
        assertEquals(0, result.productsSaved());
        assertTrue(result.errors().isEmpty());
    }

    @Test
    void duplicateProductIdUpdatesExistingProduct() throws Exception {
        Path firstFile = inputDir.resolve("batch1.json");
        Files.writeString(firstFile, """
                [
                    {"id": 1, "nom": "Laptop", "prix": 7500.0, "quantite": 10}
                ]
                """);
        processor.processFile(firstFile);

        Path secondFile = inputDir.resolve("batch2.json");
        Files.writeString(secondFile, """
                [
                    {"id": 1, "nom": "Laptop Pro", "prix": 8900.0, "quantite": 7}
                ]
                """);
        processor.processFile(secondFile);

        List<Produit> stored = database.allProduits();
        assertEquals(1, stored.size());
        assertEquals("Laptop Pro", stored.get(0).getNom());
        assertEquals(0, new BigDecimal("8900.0").compareTo(stored.get(0).getPrix()));
        assertEquals(7, stored.get(0).getQuantite());
    }

    @Test
    void databaseUnavailablePreventsSuccessfulFileMovement() throws Exception {
        Path validFile = inputDir.resolve("produits.json");
        Files.writeString(validFile, """
                [
                    {"id": 1, "nom": "Laptop", "prix": 7500.0, "quantite": 10}
                ]
                """);

        database.close();

        TransformedFileException ex = assertThrows(
                TransformedFileException.class,
                () -> processor.processFile(validFile)
        );
        assertTrue(ex.getCause() instanceof SQLException);
        assertFalse(Files.exists(outputDir.resolve("produits.json")));
        assertTrue(Files.exists(errorDir.resolve("produits.json")));
    }

    @Test
    void multipleJsonFilesAndNonJsonFileHandling() throws Exception {
        Path valid1 = inputDir.resolve("a-valid.json");
        Path invalid = inputDir.resolve("b-invalid.json");
        Path valid2 = inputDir.resolve("c-empty.json");
        Path ignored = inputDir.resolve("document.txt");

        Files.writeString(valid1, """
                [
                    {"id": 10, "nom": "Clavier", "prix": 300.0, "quantite": 15}
                ]
                """);
        Files.writeString(invalid, """
                [
                    {"id": 11, "nom": "SansQuantite", "prix": 100.0}
                ]
                """);
        Files.writeString(valid2, "[]");
        Files.writeString(ignored, "This is not a JSON file");

        FileProcessor.ProcessingResult result = processor.processAll();

        assertEquals(3, result.filesProcessed());
        assertEquals(2, result.filesSucceeded());
        assertEquals(1, result.filesFailed());
        assertEquals(1, result.productsSaved());
        assertEquals(1, result.errors().size());

        assertTrue(Files.exists(outputDir.resolve("a-valid.json")));
        assertTrue(Files.exists(errorDir.resolve("b-invalid.json")));
        assertTrue(Files.exists(outputDir.resolve("c-empty.json")));
        assertTrue(Files.exists(ignored));

        List<Produit> stored = database.allProduits();
        assertEquals(1, stored.size());
        assertEquals(10, stored.get(0).getId());
    }
}
