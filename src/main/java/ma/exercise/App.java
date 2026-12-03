package ma.exercise;

import javafx.application.Application;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

/**
 * JavaFX dashboard for triggering JSON product file processing and viewing products persisted in SQLite.
 */
public class App extends Application {

    private final ObservableList<Produit> productsData = FXCollections.observableArrayList();

    private Database database;
    private FileProcessor fileProcessor;

    private TableView<Produit> tableView;
    private Label statusLabel;
    private TextArea detailsArea;

    @Override
    public void start(Stage stage) {
        Label titleLabel = new Label("Tableau de bord - Traitement des Produits");
        titleLabel.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: #1f2937;");

        Label subtitleLabel = new Label("Traitement JSON (input/) -> Validation -> SQLite (products.db) -> Archivage (output/ & output/error/)");
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #4b5563;");

        Button processButton = new Button("Traiter les fichiers");
        processButton.setStyle("-fx-background-color: #2563eb; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 8 16;");
        processButton.setOnAction(event -> handleProcessFiles());

        Button refreshButton = new Button("Actualiser");
        refreshButton.setStyle("-fx-background-color: #e5e7eb; -fx-text-fill: #111827; -fx-font-weight: bold; -fx-padding: 8 16;");
        refreshButton.setOnAction(event -> handleRefresh());

        HBox buttonBar = new HBox(10, processButton, refreshButton);
        buttonBar.setAlignment(Pos.CENTER_LEFT);

        VBox headerBox = new VBox(6, titleLabel, subtitleLabel, buttonBar);
        headerBox.setPadding(new Insets(16, 16, 12, 16));
        headerBox.setStyle("-fx-background-color: #f9fafb; -fx-border-color: #e5e7eb; -fx-border-width: 0 0 1 0;");

        tableView = createProductTable();
        VBox.setVgrow(tableView, Priority.ALWAYS);

        statusLabel = new Label("Prêt.");
        statusLabel.setWrapText(true);
        statusLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #111827;");

        detailsArea = new TextArea();
        detailsArea.setEditable(false);
        detailsArea.setWrapText(true);
        detailsArea.setPrefRowCount(4);
        detailsArea.setPromptText("Les détails du traitement et les erreurs éventuelles apparaîtront ici.");

        VBox statusBox = new VBox(6, statusLabel, detailsArea);
        statusBox.setPadding(new Insets(12, 16, 16, 16));
        statusBox.setStyle("-fx-background-color: #f9fafb; -fx-border-color: #e5e7eb; -fx-border-width: 1 0 0 0;");

        BorderPane root = new BorderPane();
        root.setTop(headerBox);
        root.setCenter(tableView);
        root.setBottom(statusBox);
        BorderPane.setMargin(tableView, new Insets(12, 16, 12, 16));

        initializeBackend(processButton, refreshButton);

        Scene scene = new Scene(root, 820, 560);
        stage.setTitle("Tableau de bord - Produits JSON & SQLite");
        stage.setScene(scene);
        stage.show();
    }

    private TableView<Produit> createProductTable() {
        TableView<Produit> table = new TableView<>(productsData);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Aucun produit enregistré dans la base de données."));

        TableColumn<Produit, Integer> idCol = new TableColumn<>("ID");
        idCol.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getId()));
        idCol.setPrefWidth(90);

        TableColumn<Produit, String> nomCol = new TableColumn<>("Nom");
        nomCol.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getNom()));
        nomCol.setPrefWidth(320);

        TableColumn<Produit, BigDecimal> prixCol = new TableColumn<>("Prix");
        prixCol.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getPrix()));
        prixCol.setPrefWidth(160);
        prixCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    BigDecimal normalized = item.stripTrailingZeros();
                    setText(normalized.scale() < 0 ? normalized.setScale(0).toPlainString() : normalized.toPlainString());
                }
            }
        });

        TableColumn<Produit, Integer> quantiteCol = new TableColumn<>("Quantité");
        quantiteCol.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getQuantite()));
        quantiteCol.setPrefWidth(140);

        table.getColumns().addAll(List.of(idCol, nomCol, prixCol, quantiteCol));
        return table;
    }

    private void initializeBackend(Button processButton, Button refreshButton) {
        try {
            database = new Database();
            fileProcessor = new FileProcessor(database);
            refreshProductsFromDatabase();
            statusLabel.setText("Base de données connectée (" + productsData.size() + " produit(s) chargé(s)).");
            statusLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #065f46;");
        } catch (SQLException | IOException e) {
            processButton.setDisable(true);
            refreshButton.setDisable(true);
            statusLabel.setText("Erreur d'initialisation : " + e.getMessage());
            statusLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #991b1b;");
            detailsArea.setText(e.toString());
        }
    }

    private void handleProcessFiles() {
        try {
            FileProcessor.ProcessingResult result = fileProcessor.processAll();
            refreshProductsFromDatabase();

            if (result.filesProcessed() == 0) {
                statusLabel.setText("Aucun fichier JSON trouvé dans le répertoire input/.");
                statusLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #1e40af;");
                detailsArea.clear();
                return;
            }

            String summary = String.format(
                    "Traitement terminé : %d fichier(s) analysé(s) | %d réussi(s) | %d en erreur | %d produit(s) enregistré(s).",
                    result.filesProcessed(),
                    result.filesSucceeded(),
                    result.filesFailed(),
                    result.productsSaved()
            );
            statusLabel.setText(summary);

            if (result.filesFailed() > 0) {
                statusLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #b45309;");
                detailsArea.setText(String.join(System.lineSeparator(), result.errors()));
            } else {
                statusLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #065f46;");
                detailsArea.setText("Tous les fichiers ont été traités avec succès et déplacés vers output/.");
            }
        } catch (TransformedFileException | SQLException e) {
            statusLabel.setText("Erreur lors du traitement : " + e.getMessage());
            statusLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #991b1b;");
            detailsArea.setText(e.getMessage());
        }
    }

    private void handleRefresh() {
        try {
            refreshProductsFromDatabase();
            statusLabel.setText("Actualisé : " + productsData.size() + " produit(s) affiché(s) depuis SQLite.");
            statusLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #065f46;");
        } catch (SQLException e) {
            statusLabel.setText("Erreur lors de l'actualisation : " + e.getMessage());
            statusLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #991b1b;");
            detailsArea.setText(e.getMessage());
        }
    }

    private void refreshProductsFromDatabase() throws SQLException {
        List<Produit> all = database.allProduits();
        productsData.setAll(all);
    }

    @Override
    public void stop() {
        if (database != null) {
            try {
                database.close();
            } catch (SQLException ignored) {
                // Closing on exit
            }
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
