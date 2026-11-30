package vermin.app.components;

import java.io.IOException;

import ng.appserver.NGActionResults;
import ng.appserver.NGContext;
import ng.appserver.templating.NGComponent;
import vermin.app.Application;
import vermin.core.Build;

public class VMBuildPage extends NGComponent {

	public Build build;

	public VMBuildPage( NGContext context ) {
		super( context );
	}

	public String projectURL() {
		return "/project/" + build.project();
	}

	public String logURL() {
		return "/log/%s/%s".formatted( build.project(), build.number() );
	}

	public boolean isUnfinished() {
		return !build.status().isFinished();
	}

	public String status() {
		return build.status().name();
	}

	public String time() {
		return VMFormat.timestamp( build.queued() );
	}

	public String duration() {
		return VMFormat.duration( build );
	}

	public String commit() {
		return VMFormat.commit( build );
	}

	public NGActionResults cancel() throws IOException {
		Application.vermin().cancel( build.project(), build.number() );
		return Application.redirect( "/build/%s/%s".formatted( build.project(), build.number() ) );
	}
}
