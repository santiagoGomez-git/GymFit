package com.gymfit;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/progreso")
public class ProgressRestController {

    private final LogRepository logs;
    private final ExerciseRepository exercises;

    // DTO enriquecido con métricas calculadas (Volumen y 1RM estimado)
    public record ProgressPointDTO(
            Long id,
            String date,
            Double weightKg,
            Integer sets,
            Integer reps,
            Double estimated1RM,
            Double totalVolume,
            String notes
    ) {}

    // DTO para tarjetas de KPIs por ejercicio
    public record ExerciseSummaryDTO(
            Double personalRecordKg,
            Double current1RM,
            Double progressPercentage,
            int totalSessions
    ) {}

    public ProgressRestController(LogRepository logs, ExerciseRepository exercises) {
        this.logs = logs;
        this.exercises = exercises;
    }

    @GetMapping("/{exerciseId}")
    public List<ProgressPointDTO> getProgressByExercise(@PathVariable Long exerciseId) {
        if (!exercises.existsById(exerciseId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ejercicio no encontrado");
        }
        return logs.findByExerciseIdAndWeightKgIsNotNullOrderByDateAscIdAsc(exerciseId).stream()
                .map(this::toDTO)
                .toList();
    }

    @GetMapping("/{exerciseId}/resumen")
    public ExerciseSummaryDTO getSummaryByExercise(@PathVariable Long exerciseId) {
        if (!exercises.existsById(exerciseId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ejercicio no encontrado");
        }
        List<WorkoutLog> history = logs.findByExerciseIdAndWeightKgIsNotNullOrderByDateAscIdAsc(exerciseId);

        if (history.isEmpty()) {
            return new ExerciseSummaryDTO(0.0, 0.0, 0.0, 0);
        }

        double maxWeight = history.stream().mapToDouble(l -> l.weightKg).max().orElse(0.0);
        double firstWeight = history.get(0).weightKg;
        WorkoutLog lastlog = history.get(history.size()-1);
        double lastWeight = lastlog.weightKg;
        double latest1RM = calculate1RM(lastWeight, lastlog.repsCompleted);

        double progressPct = firstWeight > 0
                ? Math.round(((lastWeight - firstWeight) / firstWeight) * 1000.0) / 10.0
                : 0.0;

        return new ExerciseSummaryDTO(maxWeight, latest1RM, progressPct, history.size());
    }

    @PostMapping
    public ProgressPointDTO addProgressRecord(
            @RequestParam Long exerciseId,
            @RequestParam LocalDate date,
            @RequestParam Double weightKg,
            @RequestParam(defaultValue = "3") Integer sets,
            @RequestParam(defaultValue = "10") Integer reps,
            @RequestParam(defaultValue = "") String notes) {

        if (weightKg <= 0 || sets <= 0 || reps <= 0 || date == null || date.isAfter(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Datos de carga inválidos");
        }

        Exercise ex = exercises.findById(exerciseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ejercicio no encontrado"));

        WorkoutLog log = new WorkoutLog();
        log.routineName = "Progreso · " + ex.name;
        log.exercise = ex;
        log.date = date;
        log.minutes = 15;
        log.weightKg = weightKg;
        log.setsCompleted = sets;
        log.repsCompleted = reps;
        log.notes = notes.strip();

        return toDTO(logs.save(log));
    }

    private ProgressPointDTO toDTO(WorkoutLog l) {
        int s = l.setsCompleted != null ? l.setsCompleted : 1;
        int r = l.repsCompleted != null ? l.repsCompleted : 1;
        double e1rm = calculate1RM(l.weightKg, r);
        double volume = Math.round((l.weightKg * s * r) * 10.0) / 10.0;

        return new ProgressPointDTO(
                l.id,
                l.date != null ? l.date.toString() : "",
                l.weightKg,
                s,
                r,
                e1rm,
                volume,
                l.notes
        );
    }

    // Fórmula de Epley para estimar fuerza máxima a 1 repetición
    private double calculate1RM(double weight, Integer reps) {
        if (reps == null || reps <= 1) return weight;
        double raw = weight * (1.0 + (reps / 30.0));
        return Math.round(raw * 10.0) / 10.0;
    }
}