package tomato_live.evaluation;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval/actors")
public class EvaluationActorController {
    private final EvaluationActorService service;

    public EvaluationActorController(EvaluationActorService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreateActorsResponse createActors(@Valid @RequestBody CreateActorsRequest request) {
        return service.createActors(request);
    }
}
