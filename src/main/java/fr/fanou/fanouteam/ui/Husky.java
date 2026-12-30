package fr.fanou.fanouteam.ui;

import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;

/** Tête de husky dessinée au trait, sur une grille de 100 × 100. */
public final class Husky extends Canvas {
    public Husky(double taille, boolean penaud) {
        super(taille, taille);
        GraphicsContext g = getGraphicsContext2D();
        g.scale(taille / 100, taille / 100);
        Color gris = Color.web("#46536B"), blanc = Color.web("#F7F9FC"), noir = Color.web("#1A2233");
        // oreilles
        g.setFill(gris);
        if (penaud) {
            g.fillPolygon(new double[] {16, 2, 36}, new double[] {30, 52, 28}, 3);
            g.fillPolygon(new double[] {84, 98, 64}, new double[] {30, 52, 28}, 3);
        } else {
            g.fillPolygon(new double[] {14, 20, 46}, new double[] {46, 4, 24}, 3);
            g.fillPolygon(new double[] {86, 80, 54}, new double[] {46, 4, 24}, 3);
            g.setFill(Color.web("#F2B8A0"));
            g.fillPolygon(new double[] {21, 24, 36}, new double[] {34, 13, 24}, 3);
            g.fillPolygon(new double[] {79, 76, 64}, new double[] {34, 13, 24}, 3);
        }
        // tête, joues et museau
        g.setFill(gris);
        g.fillOval(12, 18, 76, 72);
        g.setFill(blanc);
        g.fillOval(17, 46, 38, 42);
        g.fillOval(45, 46, 38, 42);
        g.fillOval(26, 33, 20, 24);
        g.fillOval(54, 33, 20, 24);
        g.fillOval(34, 54, 32, 34);
        // yeux bleus
        for (double x : new double[] {36, 64}) {
            g.setFill(Color.web("#4FB3E8"));
            g.fillOval(x - 5.5, 41, 11, 11);
            g.setFill(noir);
            g.fillOval(x - 2.8, 43.5, 5.6, 6.5);
            g.setFill(Color.WHITE);
            g.fillOval(x - 0.5, 43.5, 2.4, 2.4);
        }
        // truffe et bouche
        g.setFill(noir);
        g.fillOval(43, 59, 14, 10);
        g.setStroke(noir);
        g.setLineWidth(1.8);
        g.setLineCap(StrokeLineCap.ROUND);
        g.strokeLine(50, 68, 50, 73);
        if (penaud) {
            g.strokeArc(41, 74, 18, 10, 20, 140, ArcType.OPEN);
            g.strokeLine(28, 37, 40, 33);
            g.strokeLine(72, 37, 60, 33);
        } else {
            g.strokeArc(39, 68, 11, 9, 180, 180, ArcType.OPEN);
            g.strokeArc(50, 68, 11, 9, 180, 180, ArcType.OPEN);
        }
    }

    public static Image icone() {
        SnapshotParameters p = new SnapshotParameters();
        p.setFill(Color.TRANSPARENT);
        return new Husky(64, false).snapshot(p, null);
    }
}
