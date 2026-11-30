package vermin.app.components;

import java.io.IOException;
import java.util.List;

import ng.appserver.NGActionResults;
import ng.appserver.NGContext;
import ng.appserver.templating.NGComponent;
import vermin.app.Application;
import vermin.core.Build;
import vermin.core.Project;
import vermin.core.ProjectStore;

public class VMProjectsPage extends NGComponent {

	public Project currentProject;
	public ProjectStore.Broken currentBroken;

	private ProjectStore.Listing _listing;

	public VMProjectsPage( NGContext context ) throws IOException {
		super( context );
		_listing = Application.vermin().projects().list();
	}

	public List<Project> projects() {
		return _listing.projects();
	}

	public List<ProjectStore.Broken> broken() {
		return _listing.broken();
	}

	public boolean hasProjects() {
		return !projects().isEmpty();
	}

	public Build currentBuild() throws IOException {
		return Application.vermin().builds().latest( currentProject.name() );
	}

	public String currentProjectURL() {
		return "/project/" + currentProject.name();
	}

	public String currentBuildURL() throws IOException {
		return "/build/%s/%s".formatted( currentProject.name(), currentBuild().number() );
	}

	public boolean hasCurrentBuild() throws IOException {
		return currentBuild() != null;
	}

	public String currentBuildTime() throws IOException {
		return hasCurrentBuild() ? VMFormat.timestamp( currentBuild().queued() ) : null;
	}

	public String currentBuildDuration() throws IOException {
		return VMFormat.duration( currentBuild() );
	}

	public NGActionResults build() throws IOException {
		return VMProjectPage.build( currentProject.name() );
	}
}
