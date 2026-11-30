package ebi.spot.neo4j2owl.exporter;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.neo4j.graphdb.GraphDatabaseService;
import org.neo4j.graphdb.Node;
import org.neo4j.graphdb.Relationship;
import org.neo4j.graphdb.Result;
import org.neo4j.graphdb.Transaction;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.formats.RDFXMLDocumentFormat;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotation;
import org.semanticweb.owlapi.model.OWLAnnotationProperty;
import org.semanticweb.owlapi.model.OWLAnnotationValue;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLIndividual;
import org.semanticweb.owlapi.model.OWLNamedIndividual;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import ebi.spot.neo4j2owl.N2OException;
import ebi.spot.neo4j2owl.N2OLog;
import ebi.spot.neo4j2owl.N2OStatic;

public class N2OExportService {

	private GraphDatabaseService db;
	private final static N2OLog logger = N2OLog.getInstance();
	private final OWLDataFactory df = OWLManager.getOWLDataFactory();
	// static IRIManager iriManager = new IRIManager();
	private N2OExportManager n2OEntityManager;
	private Set<String> qsls_with_no_matching_properties;
	
	private final static String SUBCLASS_OF = "subclassOf";
	private final static String INSTANCE_OF = "instanceOf";
	private final static String ANNOTATION_PROPERTY = "annotationProperty";
	private final static String OBJECT_PROPERTY = "objectProperty";
	
	public N2OExportService(GraphDatabaseService db) {
		this.db = db;
	}

	public N2OReturnValue owl2Export() {
		n2OEntityManager = new N2OExportManager();
		qsls_with_no_matching_properties = new HashSet<>();
		logger.resetTimer();
		N2OReturnValue returnValue = new N2OReturnValue();

		try {
			OWLOntologyManager man = OWLManager.createOWLOntologyManager();

			OWLOntology o = man.createOntology();
			addEntities(o, 0L, Long.MAX_VALUE);
			addAnnotations(o);
			addRelation(o, N2OStatic.RELTYPE_SUBCLASSOF);
			addRelation(o, N2OStatic.RELTYPE_INSTANCEOF);
			for (String rel_qsl : getRelations(OWLAnnotationProperty.class)) {
				addRelation(o, rel_qsl);
			}
			for (String rel_qsl : getRelations(OWLObjectProperty.class)) {
				addRelation(o, rel_qsl);
			}
			qsls_with_no_matching_properties.forEach(logger::log);
//			String osString = os.toString(java.nio.charset.StandardCharsets.UTF_16.name());
			List<String> ontologyChunks = saveOntologyInChunks(man, o);
			returnValue.setOntology(ontologyChunks);
			returnValue.setLog(o.getLogicalAxiomCount() + "");
		} catch (Exception e) {
			e.printStackTrace();
			returnValue.setLog(logger.getStackTrace(e));
		}
		return returnValue;
	}
	
	public N2OReturnValue owl2ExportNodes(Long skip, Long limit) {
		n2OEntityManager = new N2OExportManager();
		qsls_with_no_matching_properties = new HashSet<>();
		logger.resetTimer();
		N2OReturnValue returnValue = new N2OReturnValue();

		try {
			OWLOntologyManager man = OWLManager.createOWLOntologyManager();

			OWLOntology o = man.createOntology();
			addAnnotationProperties(o);
			addEntities(o, skip, limit);
			addAnnotations(o);
			qsls_with_no_matching_properties.forEach(logger::log);
			List<String> ontologyChunks = saveOntologyInChunks(man, o);
			returnValue.setOntology(ontologyChunks);
			returnValue.setLog(o.getLogicalAxiomCount() + "");
		} catch (Exception e) {
			e.printStackTrace();
			returnValue.setLog(logger.getStackTrace(e));
		}
		return returnValue;
	}
	
	public N2OReturnValue owl2ExportEdges(String relationType, int currentChunk, int chunkCount) {
		n2OEntityManager = new N2OExportManager();
		qsls_with_no_matching_properties = new HashSet<>();
		logger.resetTimer();
		N2OReturnValue returnValue = new N2OReturnValue();

		try {
			OWLOntologyManager man = OWLManager.createOWLOntologyManager();

			OWLOntology o = man.createOntology();
			findEntities(0L, Long.MAX_VALUE);
			if (relationType == null || relationType.isEmpty() || relationType.equals(SUBCLASS_OF)) {
				addRelation(o, N2OStatic.RELTYPE_SUBCLASSOF);
			}
			if (relationType == null || relationType.isEmpty() || relationType.equals(INSTANCE_OF)) {
				addRelation(o, N2OStatic.RELTYPE_INSTANCEOF);
			}
			if (relationType == null || relationType.isEmpty() || relationType.equals(ANNOTATION_PROPERTY)) {
				for (String rel_qsl : getRelations(OWLAnnotationProperty.class)) {
					addRelation(o, rel_qsl);
				}
			}
			if (relationType == null || relationType.isEmpty() || relationType.equals(OBJECT_PROPERTY)) {
				Set<String> objRelations = getRelations(OWLObjectProperty.class);
				List<Set<String>> chunks = splitSet(objRelations, chunkCount);
				if (currentChunk >= 0 && currentChunk < chunks.size()) {
					for (String rel_qsl : chunks.get(currentChunk)) {
						addRelation(o, rel_qsl);
					}
				}
			}
			qsls_with_no_matching_properties.forEach(logger::log);
			List<String> ontologyChunks = saveOntologyInChunks(man, o);
			returnValue.setOntology(ontologyChunks);
			returnValue.setLog(o.getLogicalAxiomCount() + "");
		} catch (Exception e) {
			e.printStackTrace();
			returnValue.setLog(logger.getStackTrace(e));
		}
		return returnValue;
	}

	private Set<String> getRelations(Class cl) {
		return n2OEntityManager.relationshipQSLs().stream()
				.filter(k -> cl.isInstance(n2OEntityManager.getRelationshipByQSL(k))).collect(Collectors.toSet());
	}

	private void addRelation(OWLOntology o, String RELTYPE) throws N2OException {
		// log("addRelation():"+RELTYPE);
		// log(mapIdEntity);
		String cypher = String.format("MATCH (n:Entity)-[r:" + RELTYPE + "]->(x:Entity) Return n,r,x");
		Result s;
		try (Transaction tx = db.beginTx()) {
			s = tx.execute(cypher);
			Objects.requireNonNull(s);
			List<OWLOntologyChange> changes = new ArrayList<>();
			while (s.hasNext()) {
				Map<String, Object> r = s.next();
				Object object = r.get("n");
				// log(r);
	            Long nid = ((Node) r.get("n")).getId();
	            Long xid = ((Node) r.get("x")).getId();
	            Relationship rp = (Relationship) r.get("r");

	            OWLAxiom ax = createAxiom(n2OEntityManager.getEntity(nid), n2OEntityManager.getEntity(xid), RELTYPE);
	            Set<OWLAnnotation> axiomAnnotations = getAxiomAnnotations(rp);
	            changes.add(new AddAxiom(o, ax.getAnnotatedAxiom(axiomAnnotations)));
			}
			if (!changes.isEmpty()) {
				try {
					o.getOWLOntologyManager().applyChanges(changes);
				} catch (Exception e) {
					String msg = "";
					for (OWLOntologyChange c : changes) {
						msg += c.toString() + "\n";
					}
					throw new N2OException(msg, e);
				}
			}
		} catch (Exception e) {
			throw new N2OException(N2OStatic.CYPHER_FAILED_TO_EXECUTE + cypher, e);
		}
	}

	private Set<OWLAnnotation> getAxiomAnnotations(Relationship rp) {
		Set<OWLAnnotation> axiomAnnotations = new HashSet<>();
		Map<String, Object> rpros = rp.getAllProperties();
		for (String propertykey : rpros.keySet()) {
			if (!N2OStatic.isN2OBuiltInProperty(propertykey)) {
				OWLAnnotationProperty ap = getAnnotationProperty(propertykey);
				Object v = rpros.get(propertykey);
				if (v.getClass().isArray()) {
					for (Object val : toObjectArray(v)) {
						OWLAnnotationValue value = getLiteral(val);
						axiomAnnotations.add(df.getOWLAnnotation(ap, value));
					}
				} else {
					OWLAnnotationValue value = getLiteral(v);
					axiomAnnotations.add(df.getOWLAnnotation(ap, value));
				}
			}
		}
		return axiomAnnotations;
	}

	private OWLAxiom createAxiom(OWLEntity e_from, OWLEntity e_to, String type) throws N2OException {

		if (type.equals(N2OStatic.RELTYPE_SUBCLASSOF)) {
			return df.getOWLSubClassOfAxiom((OWLClass) e_from, (OWLClass) e_to);
		} else if (type.equals(N2OStatic.RELTYPE_INSTANCEOF)) {
			return df.getOWLClassAssertionAxiom((OWLClass) e_to, (OWLIndividual) e_from);
		} else {
			OWLEntity p = n2OEntityManager.getRelationshipByQSL(type);
			if (p instanceof OWLObjectProperty) {
				if (e_from instanceof OWLClass) {
					if (e_to instanceof OWLClass) {
						return df.getOWLSubClassOfAxiom((OWLClass) e_from,
								df.getOWLObjectSomeValuesFrom((OWLObjectProperty) p, (OWLClass) e_to));
					} else if (e_to instanceof OWLNamedIndividual) {
						return df.getOWLSubClassOfAxiom((OWLClass) e_from,
								df.getOWLObjectHasValue((OWLObjectProperty) p, (OWLNamedIndividual) e_to));
					} else {
						logger.warning("Not deal with OWLClass-" + type + "-X");
					}
				} else if (e_from instanceof OWLNamedIndividual) {
					if (e_to instanceof OWLClass) {
						return df.getOWLClassAssertionAxiom(
								df.getOWLObjectSomeValuesFrom((OWLObjectProperty) p, (OWLClass) e_to),
								(OWLNamedIndividual) e_from);
					} else if (e_to instanceof OWLNamedIndividual) {
						return df.getOWLObjectPropertyAssertionAxiom((OWLObjectProperty) p, (OWLNamedIndividual) e_from,
								(OWLNamedIndividual) e_to);
					} else {
						logger.warning("Not deal with OWLClass-" + type + "-X");
					}
				} else {
					logger.warning("Not deal with X-" + type + "-X");
				}
			}
			if (p instanceof OWLAnnotationProperty) {
				return df.getOWLAnnotationAssertionAxiom(e_from.getIRI(),
						df.getOWLAnnotation((OWLAnnotationProperty) p, e_to.getIRI()));
			}
		}
		throw new N2OException("Unknown relationship type: " + type, new NullPointerException());
	}

	private void addAnnotations(OWLOntology o) {
		List<OWLOntologyChange> changes = new ArrayList<>();
		n2OEntityManager.entities().forEach(e -> addAnnotationsForEntity(o, changes, e));
		o.getOWLOntologyManager().applyChanges(changes);
	}

	private void addAnnotationsForEntity(OWLOntology o, List<OWLOntologyChange> changes, OWLEntity e) {
		n2OEntityManager.annotationsProperties(e)
				.forEach(qsl_anno -> addEntityForEntityAndAnnotationProperty(o, changes, e, qsl_anno));

		// Add all neo4jlabels to node
		n2OEntityManager.nodeLabels(e).forEach(
				type -> changes.add(createAnnotationAxiom(o, e, N2OStatic.ap_neo4jLabel, df.getOWLLiteral(type))));

		// Add entity declarations for all entities
		// TODO this is probably redundant with the initial addEntities(o); call.
		n2OEntityManager.nodeLabels(e).forEach(type -> changes.add(new AddAxiom(o, df.getOWLDeclarationAxiom(e))));
	}

	private void addEntityForEntityAndAnnotationProperty(OWLOntology o, List<OWLOntologyChange> changes, OWLEntity e,
			String qsl_anno) {
		if (!N2OStatic.isN2OBuiltInProperty(qsl_anno)) {
			Object annos = n2OEntityManager.annotationValues(e, qsl_anno);
			OWLAnnotationProperty annoP = getAnnotationProperty(qsl_anno);
			if (annos instanceof Collection) {
				for (Object aa : (Collection) annos) {
					if (annoP == null) {
						qsls_with_no_matching_properties.add(qsl_anno);
					} else {
						addAnnotationForEntityAndAnnotationAndValueProperty(o, changes, e, annoP, aa);
					}
				}
			}
		}
	}

	/*
	 * This method maps neo4j property value to OWL
	 */
	private void addAnnotationForEntityAndAnnotationAndValueProperty(OWLOntology o, List<OWLOntologyChange> changes,
			OWLEntity e, OWLAnnotationProperty annop, Object aa) {
		if (aa.getClass().isArray()) {
			aa = toObjectArray(aa);
			for (Object value : (Object[]) aa) {
				// System.out.println("AVV: " + value.getClass());
				// System.out.println("IRI: " + annop.getIRI());
				changes.add(createAnnotationAxiom(o, e, annop, getLiteral(value)));
			}
		} else {
			changes.add(createAnnotationAxiom(o, e, annop, getLiteral(aa)));
		}
	}

	public boolean isValidJSONObject(String test) {
		try {
			JSONObject o = new JSONObject(test);
			return (o.has("value") && o.has("annotations"));
		} catch (JSONException ex) {
			return false;
		}
	}

	private AddAxiom createAnnotationAxiom(OWLOntology o, OWLEntity e, OWLAnnotationProperty annop,
			OWLAnnotationValue literal) {
		Set<OWLAnnotation> annotations = new HashSet<>();
		if (literal.isLiteral()) {
			String lit = literal.asLiteral().or(df.getOWLLiteral("UNKNOWN")).getLiteral();
			if (isValidJSONObject(lit)) {
				JSONObject c = new JSONObject(lit);
				if (c.has("value")) {
					OWLAnnotationValue val = getLiteral(c.get("value"));
					if (c.has("annotations")) {
						Object pm = c.get("annotations");
						if (pm instanceof JSONObject) {
							for (String anno_sl : ((JSONObject) pm).keySet()) {
								if (!N2OStatic.isN2OBuiltInProperty(anno_sl)) {
									OWLAnnotationProperty annoP = getAnnotationProperty(anno_sl);
									Object annoSetValues = ((JSONObject) pm).get(anno_sl);
									if (annoSetValues instanceof JSONArray) {
										for (Object s : ((JSONArray) annoSetValues)) {
											annotations.add(df.getOWLAnnotation(annoP, getLiteral(s)));
										}
									}
								}
							}
						}
						if (!annotations.isEmpty()) {
							return new AddAxiom(o,
									df.getOWLAnnotationAssertionAxiom(annop, e.getIRI(), val, annotations));
						} else {
							return new AddAxiom(o, df.getOWLAnnotationAssertionAxiom(annop, e.getIRI(), val));
						}
					}

				}
			}
		}
		return new AddAxiom(o, df.getOWLAnnotationAssertionAxiom(annop, e.getIRI(), literal));
	}

	/*
	 * From https://stackoverflow.com/a/5608477/2451542
	 */
	private Object[] toObjectArray(Object val) {
		if (val instanceof Object[])
			return (Object[]) val;
		int arrlength = Array.getLength(val);
		Object[] outputArray = new Object[arrlength];
		for (int i = 0; i < arrlength; ++i) {
			outputArray[i] = Array.get(val, i);
		}
		return outputArray;
	}

	private OWLAnnotationValue getLiteral(Object value) {
		if (value instanceof Boolean) {
			return df.getOWLLiteral((Boolean) value);
		} else if (value instanceof Long) {
			return df.getOWLLiteral((Long) value);
		} else if (value instanceof Integer) {
			return df.getOWLLiteral((Integer) value);
		} else if (value instanceof Float) {
			return df.getOWLLiteral((Float) value);
		} else if (value instanceof Double) {
			return df.getOWLLiteral((Double) value);
		} else {
			return df.getOWLLiteral(value.toString());
		}
	}

	private OWLAnnotationProperty getAnnotationProperty(String qsl_anno) {
		// logger.info("QSL::::"+qsl_anno);
		OWLEntity e = n2OEntityManager.getRelationshipByQSL(qsl_anno);
		// logger.info("E::::"+e.getIRI().toString());
		if (e instanceof OWLAnnotationProperty) {
			return (OWLAnnotationProperty) e;
		}
		// log("Warning: QSL "+qsl_anno+" was not found!");
		return df.getOWLAnnotationProperty(IRI.create(N2OStatic.NEO4J_UNMAPPED_PROPERTY_PREFIX_URI + qsl_anno));
	}

	/*
	 * For every node labelled "Entity" in the KB, create a corresponding OWL
	 * entity, and a declaration in the ontology Nothing else is added at this step
	 * - just declarations. The main purpose is to index all entities for the next
	 * Steps in the pipeline
	 */
	private void addEntities(OWLOntology o, Long skip, Long limit) throws N2OException {
		findEntities(skip, limit);
		n2OEntityManager.entities().stream().filter(e -> !e.isBuiltIn()).forEach((e -> addDeclaration(e, o)));
	}
	
	/**
	 * Only discovers entities and updates the n2OEntityManager without adding to the Ontology.
	 * @param o 
	 * @param skip
	 * @param limit
	 * @throws N2OException
	 */
	private void findEntities(Long skip, Long limit) throws N2OException {
		String cypher = String.format("MATCH (n:Entity) Return n SKIP %d LIMIT %d", skip, limit);
		Result s;
		try (Transaction tx = db.beginTx()) {
			s = tx.execute(cypher);
			Objects.requireNonNull(s);
			s.stream().forEach(r -> createEntityForEachLabel((Node) r.get("n")));
		} catch (Exception e) {
			throw new N2OException(N2OStatic.CYPHER_FAILED_TO_EXECUTE + cypher, e);
		}
	}
	
	private void addAnnotationProperties(OWLOntology o) throws N2OException {
		String cypher = String.format("MATCH (n:AnnotationProperty) Return n");
		Result s;
		try (Transaction tx = db.beginTx()) {
			s = tx.execute(cypher);
			Objects.requireNonNull(s);
			s.stream().forEach(r -> createEntityForEachLabel((Node) r.get("n")));
			n2OEntityManager.entities().stream().filter(e -> !e.isBuiltIn()).forEach((e -> addDeclaration(e, o)));
		} catch (Exception e) {
			throw new N2OException(N2OStatic.CYPHER_FAILED_TO_EXECUTE + cypher, e);
		}
	}

	private void addDeclaration(OWLEntity e, OWLOntology o) {
		o.getOWLOntologyManager().addAxiom(o, df.getOWLDeclarationAxiom(e));
	}

	private void createEntityForEachLabel(Node n) {
		n.getLabels().forEach(l -> n2OEntityManager.createEntity(n, l.name()));
	}

	/**
	 * Serialises the ontology as RDF/XML to a temporary file and reads it back in pieces of at most
	 * CHUNK_CHARS characters. The ontology used to be written to a ByteArrayOutputStream, which cannot hold more
	 * than 2 GB however large the heap is: one relationship type over that size (VFB in_register_with,
	 * 2026-11-30) failed with a bare java.lang.OutOfMemoryError. The file is read as UTF-8 text, so a piece never
	 * ends inside a multi-byte character or between the two halves of a surrogate pair.
	 */
	private static final int CHUNK_CHARS = 250000000;

	private List<String> saveOntologyInChunks(OWLOntologyManager man, OWLOntology o) throws Exception {
		File tmp = File.createTempFile("neo4j2owl-export-", ".owl");
		try {
			try (OutputStream os = new BufferedOutputStream(new FileOutputStream(tmp), 1 << 20)) {
				man.saveOntology(o, new RDFXMLDocumentFormat(), os);
			}
			return readChunks(tmp, CHUNK_CHARS);
		} finally {
			if (!tmp.delete()) {
				tmp.deleteOnExit();
			}
		}
	}

	static List<String> readChunks(File file, int chunkChars) throws IOException {
		List<String> chunks = new ArrayList<>();
		char[] buffer = new char[(int) Math.min((long) chunkChars, Math.max(2L, file.length() + 1))];
		try (Reader in = new BufferedReader(
				new InputStreamReader(new FileInputStream(file), java.nio.charset.StandardCharsets.UTF_8), 1 << 20)) {
			int filled = 0;
			while (true) {
				int read = in.read(buffer, filled, buffer.length - filled);
				if (read > 0) {
					filled += read;
				}
				if (read < 0 || filled == buffer.length) {
					int end = filled;
					// keep a trailing high surrogate for the next piece, so each piece is valid on its own
					if (read >= 0 && end > 1 && Character.isHighSurrogate(buffer[end - 1])) {
						end--;
					}
					if (end > 0) {
						chunks.add(new String(buffer, 0, end));
					}
					System.arraycopy(buffer, end, buffer, 0, filled - end);
					filled -= end;
					if (read < 0) {
						if (filled > 0) {
							chunks.add(new String(buffer, 0, filled));
						}
						break;
					}
				}
			}
		}
		return chunks;
	}

	/**
	 * Splits the given set into exactly numChunks chunks of near-equal size (some empty when the set is smaller
	 * than numChunks), in sorted order so that a chunk holds the same elements from one call to the next. It used
	 * to return ceil(size / numChunks)-sized chunks in hash order, which gives fewer than numChunks chunks for
	 * most sizes: with 253 object properties and 50 chunks there were only 43, and asking for chunk 43 to 49 threw
	 * IndexOutOfBoundsException.
	 */
	public static <T> List<Set<T>> splitSet(Set<T> set, int numChunks) {
		List<Set<T>> chunks = new ArrayList<>();
		List<T> list = new ArrayList<>(set);
		list.sort((a, b) -> String.valueOf(a).compareTo(String.valueOf(b)));
		int n = Math.max(1, numChunks);
		for (int i = 0; i < n; i++) {
			int start = (int) ((long) i * list.size() / n);
			int end = (int) ((long) (i + 1) * list.size() / n);
			chunks.add(new HashSet<>(list.subList(start, end)));
		}
		return chunks;
	}

}
